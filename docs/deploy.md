# Deploying TrustDesk to a single server

One small VM runs everything with Docker Compose. Caddy terminates HTTPS (certificates from Let's Encrypt,
renewed automatically) and is the only container with public ports (80, 443). MySQL, the API and the document
service are reachable only inside the Docker network.

```mermaid
flowchart LR
  user((Browser)) -- HTTPS --> caddy[Caddy :443]
  caddy --> web[nginx + React]
  web -- /api --> api[Spring Boot]
  api --> mysql[(MySQL 8.4)]
  api --> doc[FastAPI doc-service]
  doc -- HTTPS --> gemini[Gemini API]
```

Sizing: 2 vCPU and 4 GB RAM is comfortable (containers are capped at about 2.6 GB in total).
All images are multi-architecture, so x86 and ARM (Oracle Ampere) both work.

## 1. Create the server

### Option A: Oracle Cloud Always Free (ARM)

1. Console → **Compute → Instances → Create instance**.
2. Image: **Canonical Ubuntu 24.04**. Shape: **VM.Standard.A1.Flex** (Ampere), 2 OCPU, 12 GB RAM, which stays
   within the Always Free allowance.
3. Add your SSH public key, create. "Out of host capacity" means the region is full right now: retry later.
4. Open ports 80 and 443 in two places:
   - **Networking → Virtual cloud networks → your VCN → Security Lists → Default** → add ingress rules for
     TCP 80 and TCP 443 from `0.0.0.0/0`.
   - On the VM itself (Oracle's Ubuntu image ships with restrictive iptables rules):

     ```bash
     sudo iptables -I INPUT 6 -m state --state NEW -p tcp --dport 80 -j ACCEPT
     sudo iptables -I INPUT 6 -m state --state NEW -p tcp --dport 443 -j ACCEPT
     sudo netfilter-persistent save
     ```

### Option B: Azure for Students

1. Portal → **Virtual machines → Create**. Image: **Ubuntu Server 24.04 LTS**. Size: any 2 vCPU / 4 GB burstable
   size the subscription offers (the live demo runs on **B2ls_v2** in **Korea Central**, about $40/month of credit).
2. Authentication: SSH public key. Inbound ports: **HTTP (80), HTTPS (443), SSH (22)**.
3. After creation, note the public IP. Deallocate the VM when you do not need it to save credit.

Pick the region with care:

- Student subscriptions only allow a few regions (check with
  `az policy assignment list --query "[].parameters.listOfAllowedLocations.value[]" -o tsv`), and many sizes show
  `NotAvailableForSubscription` (check with `az vm list-skus -l <region> --size Standard_B2`).
- The Gemini API rejects some locations, Hong Kong (`eastasia`) included, with
  `400 User location is not supported for the API use`. Test from the new server before deploying:
  `curl -s -o /dev/null -w "%{http_code}" -H "x-goog-api-key: $KEY" https://generativelanguage.googleapis.com/v1beta/models`
  must print `200`.

## 2. Install Docker and get the code

```bash
ssh ubuntu@<server-ip>            # Azure: the username you chose
curl -fsSL https://get.docker.com | sudo sh
sudo usermod -aG docker $USER && exit   # log in again so the group applies

sudo mkdir -p /opt/trustdesk && sudo chown $USER /opt/trustdesk
git clone https://github.com/Devil-2502/trustdesk.git /opt/trustdesk
cd /opt/trustdesk
```

On a 1–2 GB machine, add swap first so the Maven build does not run out of memory:

```bash
sudo fallocate -l 2G /swapfile && sudo chmod 600 /swapfile && sudo mkswap /swapfile && sudo swapon /swapfile
echo '/swapfile none swap sw 0 0' | sudo tee -a /etc/fstab
```

## 3. Configure

```bash
cp deploy/env.prod.example .env
sed -i "s/^MYSQL_ROOT_PASSWORD=.*/MYSQL_ROOT_PASSWORD=$(openssl rand -hex 16)/" .env
sed -i "s/^MYSQL_PASSWORD=.*/MYSQL_PASSWORD=$(openssl rand -hex 16)/" .env
sed -i "s/^JWT_SECRET=.*/JWT_SECRET=$(openssl rand -hex 32)/" .env
nano .env     # set DOMAIN and GEMINI_API_KEY
```

`DOMAIN` must resolve to the server's public IP before you start, or Let's Encrypt cannot issue a certificate:

- **Own domain**: add an `A` record (for example `trustdesk.example.tech → <server-ip>`).
- **No domain yet**: use sslip.io, which resolves `1-2-3-4.sslip.io` to `1.2.3.4`. Set
  `DOMAIN=<ip with dashes>.sslip.io`. Switch to a real domain later by changing this one line.

## 4. Start

```bash
docker compose -f docker-compose.prod.yml up -d --build
docker compose -f docker-compose.prod.yml logs -f api caddy
```

The first build takes a few minutes. With `DEMO_ENABLED=true`, the API then seeds the demo template
(about 45 LLM calls, 3–4 minutes) and logs `Demo template ready`. Open `https://<DOMAIN>`: the login page shows the demo
button ("Thử bản demo"), and `https://<DOMAIN>/#/status` shows the health of every service.

## 5. Operate

| Task | Command |
|---|---|
| Deploy a new version | `git pull && docker compose -f docker-compose.prod.yml up -d --build` |
| Logs | `docker compose -f docker-compose.prod.yml logs -f --tail 100 api` |
| Nightly backup (DB + uploads, keeps 7) | `crontab -e` → `15 2 * * * cd /opt/trustdesk && bash scripts/backup.sh >> backups/backup.log 2>&1` |
| Restore the database | `gunzip -c backups/db-<stamp>.sql.gz \| docker compose -f docker-compose.prod.yml exec -T mysql sh -c 'mysql -u"$MYSQL_USER" -p"$MYSQL_PASSWORD" "$MYSQL_DATABASE"'` |
| Free disk space after many builds | `docker image prune -f && docker builder prune -f` |

Demo tenants are deleted every night at 03:00 (Asia/Ho_Chi_Minh) once they are 24 hours old.

## Security checklist

- Only ports 22, 80 and 443 open; MySQL, the API and the doc-service have no published ports.
- `.env` holds every secret and is never committed; secrets are generated on the server.
- The doc-service, which spends your Gemini quota, is not reachable from the internet except `/ai/health`.
- The public demo is rate limited per IP and has a daily AI budget (`DEMO_LLM_CALLS_PER_DAY`).
- HTTPS everywhere with HSTS; Caddy renews certificates on its own.
