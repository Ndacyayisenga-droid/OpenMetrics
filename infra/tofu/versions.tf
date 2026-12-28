# Production's infrastructure (docs/infrastructure.md): the server, its firewall, DNS and the buckets.
terraform {
  required_version = ">= 1.10.0"

  required_providers {
    hcloud = {
      source  = "hetznercloud/hcloud"
      version = "~> 1.72"
    }
    cloudflare = {
      source  = "cloudflare/cloudflare"
      version = "~> 5.30"
    }
    # Hetzner Object Storage speaks the S3 API; the AWS provider creates the buckets there.
    aws = {
      source  = "hashicorp/aws"
      version = "~> 6.75"
    }
  }

  # The state lives in a bucket the owner creates by hand (docs/infrastructure.md, "First apply"); its settings come
  # from backend.hcl (see backend.hcl.example). The state is locked with a lock file next to it and encrypted on this
  # machine before upload, so the bucket holds no readable secrets.
  backend "s3" {
    key          = "production/terraform.tfstate"
    use_lockfile = true

    skip_credentials_validation = true
    skip_region_validation      = true
    skip_requesting_account_id  = true
    skip_metadata_api_check     = true
    skip_s3_checksum            = true
    use_path_style              = true
  }

  encryption {
    key_provider "pbkdf2" "state" {
      passphrase = var.state_passphrase
    }
    method "aes_gcm" "state" {
      keys = key_provider.pbkdf2.state
    }
    state {
      method   = method.aes_gcm.state
      enforced = true
    }
    plan {
      method   = method.aes_gcm.state
      enforced = true
    }
  }
}
