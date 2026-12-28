# Infrastructure

Production's infrastructure is described with [OpenTofu](https://opentofu.org) in [`infra/tofu`](../infra/tofu), so it
can be recreated from this repository:

| Resource | What |
| --- | --- |
| `hcloud_server.production` | The VM of [production.md](production.md): Ubuntu LTS, 4 vCPUs and 8 GB (`cx33`) in `fsn1`, IPv4 only, protected against deletion and rebuilds. Its first boot ([`cloud-init.yaml`](../infra/tofu/cloud-init.yaml)) installs Docker Engine and the Compose plugin from Docker's packages, creates the `deploy` user with the SSH keys, the folders `deploy.sh` uses and `/etc/openmetrics`, turns off password and root logins over SSH and caps the container logs |
| `hcloud_firewall.production` | Inbound 22/tcp, 80/tcp, 443/tcp and 443/udp only |
| `hcloud_ssh_key.deploy` | The keys in `ssh_public_keys`: the deploy workflow's and the owner's |
| `cloudflare_dns_record.apex`, `.www` | `A` records for the domain and `www` to the server, not proxied (Caddy terminates TLS and needs the visitor's address) |
| `aws_s3_bucket.backups` | The backup bucket in Hetzner Object Storage in `nbg1`, another location than the server ([backups.md](backups.md)); it cannot be destroyed by OpenTofu |
| `aws_s3_bucket.exports` | The exports and imports bucket in `fsn1`, with an 8-day expiry as a backstop to the backend's own clean-up |

Not in OpenTofu, and set up by hand as their pages say: the state bucket, the access keys of the buckets (Hetzner
creates them per project in its console), the managed Zitadel instance ([identity.md](identity.md)), the email
provider and its DNS records ([production.md](production.md), "Email"), and the repository's deploy secrets. The
settings file `/etc/openmetrics/prod.env` stays on the server and in the password manager.

## What CI checks

The *Infrastructure* job runs `tofu fmt -check`, `tofu validate` with the providers locked in
`.terraform.lock.hcl`, and `tofu test`: [`tests/production.tftest.hcl`](../infra/tofu/tests/production.tftest.hcl)
plans production against mocked providers and checks the firewall's ports, the server's protection, IPv6 off, the SSH
settings in cloud-init, the DNS records, the bucket names, the backups' other location and the exports expiry. CI
never applies; the owner does, from their own computer.

## Setting up

Once, by the owner:

1. **Accounts and tokens**, kept in the password manager:
   - a Hetzner Cloud project and an API token with read and write access (`HCLOUD_TOKEN`);
   - a Cloudflare API token that can edit the DNS of the domain's zone (`CLOUDFLARE_API_TOKEN`), and the zone ID;
   - Hetzner Object Storage credentials for the project (`AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY`);
   - a passphrase of at least 16 characters for the state (`TF_VAR_state_passphrase`). Without it the state cannot be
     read: keep a second copy.
2. **The state bucket:** in the Hetzner console, create a private bucket for the state, for example
   `openmetrics-tofu-state` in `nbg1`. Copy [`backend.hcl.example`](../infra/tofu/backend.hcl.example) to
   `backend.hcl` and [`production.tfvars.example`](../infra/tofu/production.tfvars.example) to `production.tfvars`
   and fill them in (both are ignored by git).
3. **Install OpenTofu** 1.13 or newer.

## Applying

```bash
cd infra/tofu
export HCLOUD_TOKEN=... CLOUDFLARE_API_TOKEN=... AWS_ACCESS_KEY_ID=... AWS_SECRET_ACCESS_KEY=... TF_VAR_state_passphrase=...
tofu init -backend-config=backend.hcl
tofu plan -var-file=production.tfvars -out=production.plan
tofu apply production.plan
```

Read the plan before applying: a line `must be replaced` on the server means its data would be lost. The state and
plan files are encrypted with the passphrase before they are written; the state is locked while a command runs.

After the first apply:
1. Set the repository variable `PRODUCTION_SSH_TARGET` to `deploy@<server_ipv4>` and the secret
   `PRODUCTION_SSH_KNOWN_HOSTS` to the server's host key (`ssh-keyscan <server_ipv4>`), as
   [production.md](production.md) describes.
2. Create the buckets' access keys and put them, with the endpoints from `tofu output`, into `prod.env`.
3. Copy `prod.env` to `/etc/openmetrics/prod.env` and deploy with the deploy workflow.

## Recreating production

When the server is lost, or to move to a new one:

1. In `main.tf`, set `delete_protection` and `rebuild_protection` of the server to `false` and apply. (Skip this
   when the server is already gone.)
2. `tofu apply -replace=hcloud_server.production -var-file=production.tfvars`. The DNS records follow the new
   address; with a TTL of 5 minutes visitors reach it shortly after.
3. Set the protection back to `true`, apply, and update `PRODUCTION_SSH_KNOWN_HOSTS` with the new host key.
4. Copy `prod.env` to the server, run the deploy workflow, then restore the databases from the backups
   ([backups.md](backups.md), "Restore").

Record each recreation, with how long it took, in this table:

| Date | Why | Time to serve again | By |
| --- | --- | --- | --- |
