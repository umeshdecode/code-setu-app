# CargoSetu backend + MySQL on Oracle Cloud (Always Free)

This folder runs the backend, MySQL 8.4 and Kafka with Docker Compose on one Oracle Cloud VM.
Files:

| File | What it does |
|---|---|
| `docker-compose.yml` | MySQL, Kafka, backend (port 31201), optional HTTPS (Caddy) |
| `Dockerfile` | Builds the backend jar and runs it on an image that has Chromium (needed for PDFs) |
| `.env.example` | Template for passwords and keys. Copy to `.env` on the server only |
| `setup-server.sh` | One-time VM setup: Docker, firewall ports, swap, time zone |
| `update.sh` | Pull latest code and rebuild the backend |
| `backup-db.sh` | Gzipped MySQL dump into `backups/`, keeps 14 |

Memory used when idle: backend ~0.9 GB, MySQL ~0.5 GB, Kafka ~0.35 GB. The 1 GB "E2.1.Micro"
VM is too small. Use the **Ampere A1 (ARM)** shape, which is free up to 4 CPUs and 24 GB RAM.

---

## 1. Create the VM

1. Oracle Cloud console → **☰ → Compute → Instances → Create instance**.
2. **Name:** `cargosetu-test`.
3. **Image and shape → Edit**
   - Image: **Canonical Ubuntu 24.04** (not Oracle Linux; the scripts here are for Ubuntu).
   - Shape: **Ampere → VM.Standard.A1.Flex**, **2 OCPU, 12 GB** memory (you may go to 4 / 24).
4. **Networking:** "Create new virtual cloud network" and "Create new public subnet" are fine.
   Make sure **Assign a public IPv4 address** is on.
5. **Add SSH keys:** choose **Generate a key pair for me** and click **Save private key**.
   Keep the `.key` file safe, e.g. `C:\Users\<you>\.ssh\oracle-cargosetu.key`.
6. **Boot volume:** default 47 GB is enough (free up to 200 GB total).
7. Click **Create**. When it turns green, copy the **Public IP address** (below as `SERVER_IP`).

> **"Out of capacity for shape VM.Standard.A1.Flex"** is common in busy regions. Try another
> Availability Domain in the same form, try again later, or upgrade the account to
> *Pay As You Go* (Always Free resources stay free, and capacity is easier to get).

## 2. Open the ports in Oracle's network firewall

Console → your instance → **Primary VNIC → Subnet** link → **Security Lists** →
**Default Security List** → **Add Ingress Rules**:

| Source CIDR | IP protocol | Destination port | Why |
|---|---|---|---|
| `0.0.0.0/0` | TCP | `31201` | Backend API (plain HTTP) |
| `0.0.0.0/0` | TCP | `80,443` | Only if you use HTTPS (step 7) |

Port 22 (SSH) is already open. **Never open 3306** (MySQL); use the SSH tunnel in step 8.

## 3. Connect with SSH

Windows PowerShell:

```powershell
# one time: make the key readable only by you, or ssh refuses it
icacls C:\Users\<you>\.ssh\oracle-cargosetu.key /inheritance:r /grant:r "$($env:USERNAME):(R)"

ssh -i C:\Users\<you>\.ssh\oracle-cargosetu.key ubuntu@SERVER_IP
```

The user name is `ubuntu`.

## 4. Get the code and prepare the server

On the server:

```bash
git clone -b staging https://github.com/umeshdecode/code-setu-app.git
cd code-setu-app/deploy/oracle-cloud
bash setup-server.sh
exit          # log out once so the docker group applies
```

`setup-server.sh` installs Docker, opens ports 22/80/443/31201 in Ubuntu's own firewall
(Oracle images block them with iptables even when the security list allows them), adds 4 GB
swap and sets the time zone to Asia/Kolkata.

## 5. Fill in secrets

SSH in again, then:

```bash
cd ~/code-setu-app/deploy/oracle-cloud
cp .env.example .env
openssl rand -base64 48      # copy this output into JWT_SECRET
nano .env                    # Ctrl+O, Enter to save, Ctrl+X to exit
```

Set at least `DB_PASSWORD`, `MYSQL_ROOT_PASSWORD`, `JWT_SECRET`, and the **new** AWS key
(`AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY`, `AWS_REGION`, `AWS_S3_BUCKET`).
`.env` stays on the server only; it is git-ignored. Do not paste it into chat or commit it.

## 6. Start everything

```bash
docker compose up -d --build     # first build takes ~5-10 minutes on ARM
docker compose ps                # mysql should be "healthy", app "Up"
docker compose logs -f app       # wait for "CargoSetuAppApplication Started Successfully", Ctrl+C to leave
```

Liquibase creates all tables in the `cargosetuapp` database on first start.

Check from your PC browser:

- `http://SERVER_IP:31201/public/isAlive` → `SUCCESS`
- `http://SERVER_IP:31201/swagger-ui.html` → API docs

Containers restart by themselves after a crash or VM reboot (`restart: unless-stopped`).

## 7. (Optional) HTTPS

Not needed for Android test builds (the app allows plain HTTP). Use it if you want `https://`.

1. Make sure ports 80 and 443 are in the security list (step 2).
2. In `.env` set `API_DOMAIN` to your domain, or with no domain use the free
   `SERVER-IP-WITH-DASHES.sslip.io`, e.g. for `140.238.1.2` → `140-238-1-2.sslip.io`.
3. `docker compose --profile https up -d`

Caddy gets a Let's Encrypt certificate automatically. API: `https://140-238-1-2.sslip.io`.

## 8. Build the mobile app against this server

The app reads the server address from `API_BASE_URL` at build time (`lib/util/url_const.dart`).
On your PC, in the `CargoSetu-Mobile` folder:

```powershell
flutter build apk --release --dart-define=API_BASE_URL=http://SERVER_IP:31201
# with HTTPS:  --dart-define=API_BASE_URL=https://140-238-1-2.sslip.io
```

The APK is at `build\app\outputs\flutter-apk\app-release.apk`. To run on a connected phone
instead: `flutter run --dart-define=API_BASE_URL=http://SERVER_IP:31201`.
No trailing slash in the URL.

## 9. Look at the database from your PC

MySQL is not exposed to the internet. Open an SSH tunnel and keep the window open:

```powershell
ssh -i C:\Users\<you>\.ssh\oracle-cargosetu.key -N -L 3307:127.0.0.1:3306 ubuntu@SERVER_IP
```

Then in MySQL Workbench / DBeaver connect to host `127.0.0.1`, port `3307`,
user = `DB_USERNAME`, password = `DB_PASSWORD`, database `cargosetuapp`.

Quick console on the server: `docker compose exec mysql mysql -u cargosetu -p cargosetuapp`

## 10. Everyday commands (on the server, in this folder)

| Task | Command |
|---|---|
| Deploy latest `staging` | `bash update.sh` (or `bash update.sh master`) |
| Backend logs | `docker compose logs -f --tail 200 app` |
| Restart backend | `docker compose restart app` |
| Stop / start all | `docker compose stop` / `docker compose up -d` |
| Back up DB now | `bash backup-db.sh` |
| Daily backup at 2 AM | `crontab -e`, add `0 2 * * * bash ~/code-setu-app/deploy/oracle-cloud/backup-db.sh` |
| Restore a backup | `gunzip -c backups/FILE.sql.gz \| docker compose exec -T mysql sh -c 'mysql -uroot -p"$MYSQL_ROOT_PASSWORD" cargosetuapp'` |
| Disk / memory | `df -h`, `free -h`, `docker stats` |

`docker compose down -v` **deletes the database**. Use `docker compose down` (no `-v`) to keep it.

## Notes

- OTP, email and SMS are in mock mode (`app.auth.otp.mock=true` etc. in `application.properties`).
- Oracle may reclaim an Always Free VM that stays almost idle (CPU under ~20%) for 7 days.
  Pay As You Go accounts are not affected.
- The backend pings `KEEPALIVE_BASEURL` every 3 minutes; `.env.example` points it at this server.
