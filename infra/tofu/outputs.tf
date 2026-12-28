output "server_ipv4" {
  description = "The server's address: the A records point to it, and PRODUCTION_SSH_TARGET is deploy@<address>."
  value       = hcloud_server.production.ipv4_address
}

output "backup_bucket" {
  description = "BACKUP_S3_ENDPOINT and BACKUP_S3_BUCKET."
  value = {
    endpoint = "https://${var.backup_location}.your-objectstorage.com"
    bucket   = aws_s3_bucket.backups.bucket
    region   = var.backup_location
  }
}

output "exports_bucket" {
  description = "EXPORTS_S3_ENDPOINT and EXPORTS_S3_BUCKET."
  value = {
    endpoint = "https://${var.storage_location}.your-objectstorage.com"
    bucket   = aws_s3_bucket.exports.bucket
    region   = var.storage_location
  }
}
