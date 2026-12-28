variable "state_passphrase" {
  description = "Passphrase that encrypts the state and plans (at least 16 characters); kept in the password manager."
  type        = string
  sensitive   = true
}

variable "domain" {
  description = "The public domain of the dashboard and the API (DOMAIN in prod.env)."
  type        = string
  default     = "open-metrics.com"
}

variable "cloudflare_zone_id" {
  description = "The Cloudflare zone of the domain."
  type        = string
}

variable "location" {
  description = "Hetzner location of the server."
  type        = string
  default     = "fsn1"
}

variable "server_type" {
  description = "Hetzner server type: 4 vCPUs and 8 GB of memory at least (docs/production.md)."
  type        = string
  default     = "cx33"
}

variable "image" {
  description = "The server's system: a current Ubuntu LTS."
  type        = string
  default     = "ubuntu-24.04"
}

variable "ssh_public_keys" {
  description = "SSH public keys allowed to log in as `deploy`: the deploy workflow's key and the owner's."
  type        = map(string)
}

variable "ssh_source_ips" {
  description = "Addresses allowed to reach SSH; the deploy workflow runs on GitHub's runners, whose addresses change."
  type        = list(string)
  default     = ["0.0.0.0/0", "::/0"]
}

variable "storage_location" {
  description = "Hetzner Object Storage location of the exports bucket (near the server)."
  type        = string
  default     = "fsn1"
}

variable "backup_location" {
  description = "Hetzner Object Storage location of the backup bucket: another location than the server."
  type        = string
  default     = "nbg1"

  validation {
    condition     = var.backup_location != var.location
    error_message = "The backups must be stored in another location than the server (docs/backups.md)."
  }
}

variable "backup_bucket" {
  description = "Name of the backup bucket (BACKUP_S3_BUCKET)."
  type        = string
  default     = "openmetrics-backups"
}

variable "exports_bucket" {
  description = "Name of the exports and imports bucket (EXPORTS_S3_BUCKET)."
  type        = string
  default     = "openmetrics-exports"
}
