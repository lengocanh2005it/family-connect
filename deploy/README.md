# Deploy

The Ubuntu VM runs two APIs, two PostgreSQL 16 databases, and one Caddy proxy. Each environment has a separate database volume, Blob container, credential set, and Docker network.

| Environment | HTTPS host | Purpose |
|---|---|---|
| prod | api.ngocanh2005it.site | Instructor and class demo |
| sandbox | sandbox-api.ngocanh2005it.site | Team testing with synthetic data |

## Server setup

The deployed VM uses Ubuntu 24.04 LTS with 2 vCPU, 4 GB RAM, a 30 GB OS disk, and static public IP 104.208.74.125. Azure East Asia supports the selected Standard_B2als_v2 subscription SKU. Its quoted compute price is $0.0526/hour. Disk, public IP, and transfer are billed separately.

Install Docker Engine and the Compose plugin using the official Ubuntu installation instructions. Configure a non-root SSH user with key authentication, disable password and root login, allow 80/443 publicly, and restrict port 22 to the operator's public IP.

The networks use 172.28.10.0/24 and 172.28.20.0/24. Docker assigns dynamic addresses from each subnet's upper /25, leaving .2 available for Caddy, the trusted proxy for the corresponding API. Check for overlap with existing host networks.

Media is stored in private Azure Blob containers. The VM's system-assigned managed identity must have `Storage Blob Data Contributor` on the storage account. Set `AZURE_STORAGE_ACCOUNT_NAME` and the environment-specific `AZURE_STORAGE_CONTAINER_NAME` in each env file. The API uses `DefaultAzureCredential`, so no storage key or SAS token belongs in the env files.

## GHCR images

The api-image workflow builds runtime and migration images on pushes to main, version tags, and manual dispatch. Keep the packages private. Authenticate on the VM with a classic PAT granting read:packages and an account with package access. Pass the token through stdin.

```bash
printf '%s' "$GHCR_READ_TOKEN" | docker login ghcr.io -u lengocanh2005it --password-stdin
unset GHCR_READ_TOKEN
```

Docker stores the login in the deploy user's Docker configuration. Protect the home directory and rotate the PAT when access changes.

## Configure

```bash
cd family-connect/deploy
umask 077
cp .env.example .env
cp .env.example .env.sandbox
chmod 600 .env .env.sandbox
```

Set PROD_HOST, SANDBOX_HOST, and ACME_EMAIL in .env. Point both hostname A records at the VM IP. Set different POSTGRES_PASSWORD and JWT_SECRET values in the two environment files. Generate URL-safe values with openssl rand -hex 32, because the password is embedded in the database connection URL. PostgreSQL initialization variables apply to an empty database volume.

Set API_IMAGE to ghcr.io/lengocanh2005it/family-connect-api:sha-<full-commit-sha>. The deployment automatically pulls the corresponding tag with -migrate appended. Sandbox and prod can use different commits.

Generate a Swagger password hash interactively, then set DOCS_USER and DOCS_HASH in .env. Enclose the hash in single quotes to preserve dollar signs.

```bash
docker run --rm -it caddy:2-alpine caddy hash-password
```

## Start and update

```bash
cd family-connect/deploy
bash deploy.sh sandbox
bash deploy.sh prod
docker compose --env-file .env -f docker-compose.shared.yml up -d
curl --fail https://api.ngocanh2005it.site/health
curl --fail https://sandbox-api.ngocanh2005it.site/health
```

Each deployment waits for the database, applies migrations, and waits for API health. Caddy handles HTTPS and WebSocket upgrades. Routes matching /docs* require Basic Auth.

For updates, retrieve the latest deploy files, take a backup, change the environment's API_IMAGE, and run deploy.sh for that environment. Review migration compatibility with the running API. Rolling back an image does not undo migrations.

## Continuous deployment (push to main)

`.github/workflows/deploy.yml` runs after `api-image` succeeds on `main`: it SSHs to the VM and runs `deploy/deploy-image.sh <stack> <full-sha>` for prod, then sandbox (pull, migrate, restart, smoke check). It can also be run manually (`workflow_dispatch`) with an optional `sha` input.

One-time setup on the VM (run once, as the deploy user):

```bash
cd ~/family-connect
git pull origin main
chmod +x deploy/deploy-image.sh
```

Generate a dedicated deploy key and add the public key to the deploy user's `authorized_keys`:

```bash
ssh-keygen -t ed25519 -f ~/.ssh/id_cd -C "github-actions-cd" -N ""
cat ~/.ssh/id_cd.pub >> ~/.ssh/authorized_keys
ssh-keyscan -H 104.208.74.125
```

Store the private key (`~/.ssh/id_cd`) as the GitHub secret `VM_SSH_KEY` and the `ssh-keyscan` output as `VM_KNOWN_HOSTS`:

```bash
gh secret set VM_SSH_KEY < ~/.ssh/id_cd
ssh-keyscan -H 104.208.74.125 | gh secret set VM_KNOWN_HOSTS
```

Defaults are host `104.208.74.125`, user `azureuser`, dir `~/family-connect/deploy`; override with repository variables `VM_HOST`, `VM_USER`, `VM_DEPLOY_DIR`.

### One-time migration from the old media volume

Stop the environment's API while running this migration, then deploy the Blob-enabled image. The script mounts the old `media` volume read-only, uploads each database-referenced file, and downloads it again to verify its size and SHA-256 checksum. Existing blobs are verified before reuse. The old volume stays intact for recovery.

```bash
bash migrate-media-to-blob.sh sandbox
bash migrate-media-to-blob.sh prod
```

## Backup and restore

Run bash backup.sh to back up both databases and both private Blob containers. BACKUP_DIR defaults to /home/deploy/backups. Completed archives retain 14 days. Copy archives off the VM to recover from a VM failure.

Example user crontab with the actual checkout and home paths.

```cron
15 2 * * * BACKUP_DIR=/home/azureuser/backups /bin/bash /home/azureuser/family-connect/deploy/backup.sh >> /home/azureuser/backup.log 2>&1
```

Test restoration into an empty isolated database. Restore matching media while writes are stopped, then verify register, login, and media access. The database and media archives are sequential snapshots. Stop writes for an exact cross-storage recovery point.

```bash
gunzip -c /path/to/fc-prod-TIMESTAMP.sql.gz | docker compose --env-file .env -f docker-compose.prod.yml exec -T db sh -c 'psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB"'
```

## Data deletion requests

`POST /v1/me/deletion-requests` only records a request (ADR 0008). Nothing notifies the operator and there is no admin page, so look for open requests by hand:

```bash
docker compose --env-file .env -f docker-compose.prod.yml exec -T db sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -c "SELECT profile_id, created_at FROM data_deletion_requests WHERE state = '"'"'PENDING'"'"' ORDER BY created_at"'
```

**There is no tested procedure for the deletion itself.** Do not simply delete the `profiles` row in production:

- A Family Owner must transfer ownership or dissolve the family first, or the family is left without an Owner.
- `messages.media_id` restricts the deletion of a photo that a message still uses, so the cascade may be refused.
- Deleting the rows does not delete the photo files. The cleanup job finds files through their `media_objects` rows, so files without a row stay in the Blob container.

Write and test the procedure on the sandbox with synthetic accounts, and take a backup, before the first real request. Old backups keep the data until their 14 days end.

## Sandbox reset

This removes sandbox database data. Blob media is isolated in the sandbox container and is removed separately only when you explicitly delete that container. Stop Caddy first to release its network attachment.

```bash
docker compose --env-file .env -f docker-compose.shared.yml down
docker compose --env-file .env.sandbox -f docker-compose.sandbox.yml down -v
bash deploy.sh sandbox
docker compose --env-file .env -f docker-compose.shared.yml up -d
```

## Android and shutdown

Build the debug APK with API_BASE_URL set to the sandbox HTTPS URL. Set the release URL in app/app/build.gradle.kts to prod before distributing a release APK.

Set APP_LINK_SHA256_FINGERPRINTS in the environment file to the SHA-256 fingerprint of the signing certificate (`apksigner verify --print-certs app-release.apk`, as colon-separated hex) and redeploy. Without it `/.well-known/assetlinks.json` is empty and Android opens invite links in the browser instead of the app.

After the defense, take a final off-VM backup, revoke deployment credentials, remove API DNS records, and delete the Azure resource group to stop resource charges.
