# Tokens come from the environment, never from files: HCLOUD_TOKEN, CLOUDFLARE_API_TOKEN, and AWS_ACCESS_KEY_ID and
# AWS_SECRET_ACCESS_KEY for Hetzner Object Storage (docs/infrastructure.md).
provider "hcloud" {}

provider "cloudflare" {}

# One AWS provider per Object Storage location; Hetzner accepts the same S3 key in every location of a project.
provider "aws" {
  alias  = "storage"
  region = var.storage_location
  endpoints {
    s3 = "https://${var.storage_location}.your-objectstorage.com"
  }
  s3_use_path_style           = true
  skip_credentials_validation = true
  skip_region_validation      = true
  skip_requesting_account_id  = true
  skip_metadata_api_check     = true
}

provider "aws" {
  alias  = "backup"
  region = var.backup_location
  endpoints {
    s3 = "https://${var.backup_location}.your-objectstorage.com"
  }
  s3_use_path_style           = true
  skip_credentials_validation = true
  skip_region_validation      = true
  skip_requesting_account_id  = true
  skip_metadata_api_check     = true
}

locals {
  labels = { service = "openmetrics", environment = "production" }
}

# --- The server ---

resource "hcloud_ssh_key" "deploy" {
  for_each   = var.ssh_public_keys
  name       = "openmetrics-${each.key}"
  public_key = each.value
  labels     = local.labels
}

# Inbound SSH, HTTP and HTTPS (with HTTP/3) only; everything else is dropped (docs/production.md).
resource "hcloud_firewall" "production" {
  name   = "openmetrics-production"
  labels = local.labels

  rule {
    description = "SSH, keys only"
    direction   = "in"
    protocol    = "tcp"
    port        = "22"
    source_ips  = var.ssh_source_ips
  }
  rule {
    description = "HTTP, redirected to HTTPS"
    direction   = "in"
    protocol    = "tcp"
    port        = "80"
    source_ips  = ["0.0.0.0/0", "::/0"]
  }
  rule {
    description = "HTTPS"
    direction   = "in"
    protocol    = "tcp"
    port        = "443"
    source_ips  = ["0.0.0.0/0", "::/0"]
  }
  rule {
    description = "HTTP/3"
    direction   = "in"
    protocol    = "udp"
    port        = "443"
    source_ips  = ["0.0.0.0/0", "::/0"]
  }
}

resource "hcloud_server" "production" {
  name         = "openmetrics-production"
  server_type  = var.server_type
  image        = var.image
  location     = var.location
  ssh_keys     = [for key in hcloud_ssh_key.deploy : key.id]
  firewall_ids = [hcloud_firewall.production.id]
  labels       = local.labels
  user_data = templatefile("${path.module}/cloud-init.yaml", {
    ssh_public_keys = values(var.ssh_public_keys)
  })

  # IPv4 only: without IPv6 in Docker every IPv6 visitor would arrive with the same address (docs/production.md).
  public_net {
    ipv4_enabled = true
    ipv6_enabled = false
  }

  # The databases live on this server: replacing it loses everything since the last backup. Turn protection off
  # deliberately before a planned replacement (docs/infrastructure.md, "Recreating production").
  delete_protection  = true
  rebuild_protection = true

  lifecycle {
    # A changed cloud-init would replace the server; it only matters at creation.
    ignore_changes = [user_data, ssh_keys, image]
  }
}

# --- DNS (Cloudflare, not proxied: Caddy terminates TLS and must see the visitor's address) ---

resource "cloudflare_dns_record" "apex" {
  zone_id = var.cloudflare_zone_id
  name    = var.domain
  type    = "A"
  content = hcloud_server.production.ipv4_address
  ttl     = 300
  proxied = false
  comment = "Open Metrics production (infra/tofu)"
}

resource "cloudflare_dns_record" "www" {
  zone_id = var.cloudflare_zone_id
  name    = "www.${var.domain}"
  type    = "A"
  content = hcloud_server.production.ipv4_address
  ttl     = 300
  proxied = false
  comment = "Open Metrics production (infra/tofu)"
}

# --- Buckets ---

# Backups, in another location than the server (docs/backups.md). The backup job deletes old backups itself, so no
# versioning and no object lock.
resource "aws_s3_bucket" "backups" {
  provider = aws.backup
  bucket   = var.backup_bucket

  lifecycle {
    prevent_destroy = true
  }
}

# Exports and imports, near the server (docs/production.md, "Object storage"). Downloads and uploads go straight to
# it through presigned links.
resource "aws_s3_bucket" "exports" {
  provider = aws.storage
  bucket   = var.exports_bucket
}

# The backend deletes exports after openmetrics.exports.retention (7 days) and imported files when the import ends;
# this is the backstop for anything it misses, a day later.
resource "aws_s3_bucket_lifecycle_configuration" "exports" {
  provider = aws.storage
  bucket   = aws_s3_bucket.exports.id

  rule {
    id     = "expire"
    status = "Enabled"
    filter {}
    expiration {
      days = 8
    }
    abort_incomplete_multipart_upload {
      days_after_initiation = 1
    }
  }
}
