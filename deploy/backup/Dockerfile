# syntax=docker/dockerfile:1
#
# The backup job of production (docs/backups.md): nightly PostgreSQL dump and base backup, WAL every minute for
# point-in-time recovery, and ClickHouse BACKUP, encrypted with age
# and uploaded to S3-compatible object storage in another location, plus the restore script. The PostgreSQL image,
# so pg_dump and pg_restore match the server's version; aws-cli uploads, age encrypts, curl talks to ClickHouse.
#   docker build -t openmetrics-backup deploy/backup

FROM postgres:18.7-alpine
# Some S3-compatible providers reject the checksums aws-cli sends by default since 2025.
ENV AWS_REQUEST_CHECKSUM_CALCULATION=when_required AWS_RESPONSE_CHECKSUM_VALIDATION=when_required
# aws-cli uses path-style addresses (https://endpoint/bucket/key), which every S3-compatible provider supports.
RUN apk add --no-cache aws-cli age curl tar \
    && mkdir -p /root/.aws && printf '[default]\ns3 =\n  addressing_style = path\n' > /root/.aws/config
COPY --chmod=755 backup.sh wal.sh restore.sh pitr.sh reapply.sh entrypoint.sh /usr/local/bin/
COPY reapply-deletions.sql reapply-retention.sql /usr/local/share/openmetrics/
ENTRYPOINT ["/usr/local/bin/entrypoint.sh"]
