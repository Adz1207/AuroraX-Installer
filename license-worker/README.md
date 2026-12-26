# AuroraX License Worker (Cloudflare Workers + D1 + Telegram Admin Bot)

Backend gratis berbasis **Cloudflare Workers + Cloudflare D1** untuk mengelola lisensi berlangganan pengguna non-member Aurora langsung dari HP melalui **Bot Telegram Admin**.

## Fitur Utama
- **Langganan berbasis waktu (`expires_at`)** dengan masa toleransi offline (**3 hari**).
- **1 Lisensi = 1 HP Aktif, Bebas Pindah Device:** saat user memasukkan kode di HP baru, sesi HP lama otomatis dilepas pada pengecekan berikutnya (`DEVICE_TRANSFERRED`).
- **Signed Offline Token (ECDSA P-256 SHA-256):** payload ditandatangani di Worker dan diverifikasi lokal di APK menggunakan public key tertanam.
- **Bot Telegram Admin:** kelola lisensi langsung dari HP (`/gen`, `/genbulk`, `/extend`, `/info`, `/reset`, `/revoke`, `/unrevoke`, `/list`, `/stats`).

---

## Panduan Setup (Bisa Langsung dari HP lewat Browser / Termux)

### 1. Buat Bot Telegram & Ambil Admin ID
1. Buka `@BotFather` di Telegram → kirim `/newbot` → salin **Bot Token**.
2. Buka `@userinfobot` di Telegram → salin **Id** angka Telegram Anda (untuk `ADMIN_TELEGRAM_IDS`).

### 2. Buat Database D1 di Cloudflare
1. Buka **Cloudflare Dashboard → Storage & Databases → D1 SQL Database → Create**.
2. Nama database: `aurorax-licenses`.
3. Buka tab **Console** di database tersebut, lalu salin & jalankan seluruh isi [`schema.sql`](./schema.sql).

### 3. Deploy Cloudflare Worker
**Cara paling mudah via Cloudflare Dashboard (tanpa PC):**
1. Buka **Workers & Pages → Create → Create Worker**, beri nama `aurorax-license-worker`, lalu klik **Deploy**.
2. Klik **Edit code**, ganti seluruh isi `worker.js` dengan isi [`src/index.js`](./src/index.js), lalu klik **Deploy**.
3. Buka **Settings → Bindings → Add → D1 database**:
   - Variable name: `DB`
   - D1 database: `aurorax-licenses`
4. Buka **Settings → Domains & Routes → Add → Custom Domain**:
   - Domain: `api.getauroramodule.my.id`
   *(Cloudflare otomatis membuat DNS record dan SSL HTTPS-nya.)*

### 4. Isi 4 Worker Secrets (Wajib)
Di menu **Settings → Variables and Secrets → Add** (pilih tipe **Secret**):

| Nama Variable | Isi |
| :--- | :--- |
| `LICENSE_SIGNING_PRIVATE_KEY` | Private key PKCS#8 Base64 (pasangan dari public key yang tertanam di APK) |
| `TELEGRAM_BOT_TOKEN` | Token bot dari `@BotFather` |
| `TELEGRAM_WEBHOOK_SECRET` | String acak rahasia buatan sendiri (mis. `aurora_wh_9f82a7c4e1`) |
| `ADMIN_TELEGRAM_IDS` | ID angka Telegram admin (pisahkan koma jika lebih dari 1 admin) |

### 5. Hubungkan ke Bot Telegram Anda

#### Opsi A: Gabungkan ke Bot Telegram Existing di VPS *(Direkomendasikan bila bot sudah aktif di VPS)*
**Jangan** jalankan `setWebhook` ke Cloudflare! Cukup tambahkan Secret **`ADMIN_API_SECRET`** (teks acak rahasia) di Worker, lalu bot VPS Anda memanggil endpoint berikut dengan header `Authorization: Bearer <ADMIN_API_SECRET>`:

| Method & Endpoint | Body / Query | Fungsi |
| :--- | :--- | :--- |
| `POST /v1/admin/licenses/generate` | `{"days":30,"count":1,"note":"Budi"}` | Buat 1–20 kode lisensi baru |
| `POST /v1/admin/licenses/extend` | `{"licenseKey":"AURORA-...","days":30}` | Perpanjang masa aktif |
| `POST /v1/admin/licenses/revoke` | `{"licenseKey":"AURORA-..."}` | Cabut / blokir lisensi |
| `POST /v1/admin/licenses/unrevoke` | `{"licenseKey":"AURORA-..."}` | Aktifkan kembali lisensi |
| `POST /v1/admin/licenses/reset` | `{"licenseKey":"AURORA-..."}` | Lepas perangkat terikat |
| `GET /v1/admin/licenses/info?key=AURORA-...` | — | Cek detail, sisa hari & device aktif |
| `GET /v1/admin/licenses/list?filter=active` | `filter`: `active` / `expired` / `revoked` / `all` | Daftar 20 lisensi terbaru |
| `GET /v1/admin/licenses/stats` | — | Statistik total lisensi |

#### Opsi B: Bot Telegram Standalone Khusus di Cloudflare Webhook
Buka URL berikut di browser (ganti `<BOT_TOKEN>` dan `<WEBHOOK_SECRET>`):

```text
https://api.telegram.org/bot<BOT_TOKEN>/setWebhook?url=https://api.getauroramodule.my.id/telegram/<WEBHOOK_SECRET>&secret_token=<WEBHOOK_SECRET>
```

Jika muncul `{"ok":true,"result":true,"description":"Webhook was set"}`, langsung chat `/help` atau `/gen 30 Tes` ke bot Anda!
