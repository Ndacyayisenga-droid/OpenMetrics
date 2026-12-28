# Checks the plan of production without credentials: the providers are mocked (`tofu test`, docs/infrastructure.md).
mock_provider "hcloud" {
  mock_resource "hcloud_server" {
    defaults = {
      ipv4_address = "203.0.113.10"
    }
  }
  mock_resource "hcloud_ssh_key" {
    defaults = {
      id = "1"
    }
  }
  mock_resource "hcloud_firewall" {
    defaults = {
      id = "2"
    }
  }
}

mock_provider "cloudflare" {}

mock_provider "aws" {
  alias = "storage"
}

mock_provider "aws" {
  alias = "backup"
}

variables {
  state_passphrase   = "test-only-passphrase"
  cloudflare_zone_id = "zone"
  ssh_public_keys = {
    deploy = "ssh-ed25519 AAAA deploy"
  }
}

run "server" {
  command = plan

  assert {
    condition     = hcloud_server.production.delete_protection && hcloud_server.production.rebuild_protection
    error_message = "The server holds the databases: it must be protected against deletion and rebuilds."
  }
  assert {
    condition     = one(hcloud_server.production.public_net).ipv6_enabled == false
    error_message = "IPv6 must stay off: Docker would give every IPv6 visitor the same address."
  }
  assert {
    condition     = strcontains(hcloud_server.production.user_data, "ssh-ed25519 AAAA deploy")
    error_message = "cloud-init must authorize the deploy key."
  }
  assert {
    condition     = strcontains(hcloud_server.production.user_data, "PasswordAuthentication no")
    error_message = "SSH must accept keys only."
  }
}

run "firewall" {
  command = plan

  assert {
    condition = toset([for rule in hcloud_firewall.production.rule : "${rule.protocol}/${rule.port}"]) == toset([
      "tcp/22", "tcp/80", "tcp/443", "udp/443",
    ])
    error_message = "Only SSH, HTTP, HTTPS and HTTP/3 may be open."
  }
  assert {
    condition     = alltrue([for rule in hcloud_firewall.production.rule : rule.direction == "in"])
    error_message = "The firewall has inbound rules only."
  }
}

run "dns" {
  command = plan

  assert {
    condition     = cloudflare_dns_record.apex.content == "203.0.113.10" && cloudflare_dns_record.www.content == "203.0.113.10"
    error_message = "The A records must point to the server."
  }
  assert {
    condition     = !cloudflare_dns_record.apex.proxied && !cloudflare_dns_record.www.proxied
    error_message = "The records must not be proxied: Caddy terminates TLS and needs the visitor's address."
  }
  assert {
    condition     = cloudflare_dns_record.apex.name == "open-metrics.com" && cloudflare_dns_record.www.name == "www.open-metrics.com"
    error_message = "The records are the domain and its www."
  }
}

run "buckets" {
  command = plan

  assert {
    condition     = aws_s3_bucket.backups.bucket == "openmetrics-backups" && aws_s3_bucket.exports.bucket == "openmetrics-exports"
    error_message = "The buckets have the names prod.env expects."
  }
  assert {
    condition     = output.backup_bucket.endpoint != output.exports_bucket.endpoint
    error_message = "Backups must be stored in another location than the server's."
  }
  assert {
    condition     = aws_s3_bucket_lifecycle_configuration.exports.rule[0].expiration[0].days >= 8
    error_message = "The exports backstop must not delete files before the backend's 7-day retention."
  }
}

run "backups_elsewhere" {
  command = plan

  variables {
    backup_location = "fsn1"
  }

  expect_failures = [var.backup_location]
}
