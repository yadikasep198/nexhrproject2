# NexHR — Phase 10H Reliability, DR & Operational Runbooks

> **Status Kejujuran Operasional:** Dokumen ini adalah prosedur operasional & rencana pemulihan bencana (*proposed baseline*). Backup otomatis live, PITR, replikasi Storage, CI/CD, APM terpusat, `pg_cron`, dan uji restore pada project Supabase live **BELUM DIEKSEKUSI / BLOCKED** karena kredensial project live belum tersedia di repositori ini. Jangan mengklaim target RPO/RTO sebagai hasil terverifikasi sebelum latihan pemulihan (*restore drill*) benar-benar lulus.

---

## 1. Pemisahan Environment

| Environment | Tujuan | Data | Konfigurasi Wajib | Larangan |
|---|---|---|---|---|
| `LOCAL_DEV` | Pengembangan Android & unit test | Sintetis / preview in-memory | `.env` lokal non-produksi, `isDebugBuild=true` | Dilarang mengarah ke host Supabase `PRODUCTION` |
| `AUTOMATED_TEST` | JVM / Robolectric / static SQL audit | Sintetis deterministik | Fixture terisolasi | Dilarang memanggil API live produksi atau mengirim notifikasi riil |
| `STAGING` | Validasi migrasi SQL, RLS, Edge Functions & UAT | Sintetis mirip produksi (tanpa PII nyata) | Project Supabase terpisah + Secrets terpisah | Dilarang berbagi database/bucket/webhook dengan `PRODUCTION` |
| `PRODUCTION` | Operasional tenant B2B riil | Data pelanggan terlindungi UU PDP | `isDebugBuild=false`, HTTPS + publishable key saja di APK, `service_role` hanya di server/Edge Function | Dilarang `isPreviewModeActive=true` atau debug signing |

Validasi klien diterapkan di `EnvironmentGuard.validate(...)` (`app/src/main/java/com/example/core/reliability/OperationalReliability.kt`) dan `SupabaseConfig.isSafePublishableKey` (`app/src/main/java/com/example/core/network/SupabaseReadiness.kt`).

---

## 2. Target RPO / RTO (USULAN — BELUM TERVERIFIKASI)

| Skenario Gangguan | Target RPO (Usulan) | Target RTO (Usulan) | Status Verifikasi |
|---|---|---|---|
| Kegagalan aplikasi Android / rilis buruk | 0 (state ada di server/antrean lokal) | 15–30 menit (rollback rilis / halt rollout) | **BLOCKED** — belum ada pipeline rilis |
| Kegagalan migrasi database | ≤ 15 menit (snapshot sebelum migrasi) | ≤ 60 menit (rollback manual / restore staging→prod) | **BLOCKED** — belum ada DB live |
| Kehilangan/korupsi data PostgreSQL | ≤ 24 jam (daily backup) / ≤ 5 menit (jika PITR aktif) | ≤ 4 jam | **BLOCKED** — bergantung paket & konfigurasi Supabase |
| Insiden bucket Supabase Storage (selfie, lampiran, slip PDF) | ≤ 24 jam (replikasi objek eksternal terpisah) | ≤ 4 jam | **NOT IMPLEMENTED** — backup Postgres **tidak** mencakup file Storage |
| Outage regional / penyedia cloud | ≤ 1 jam (jika replikasi lintas region diaktifkan) | ≤ 8 jam | **NOT IMPLEMENTED** — belum ada multi-region DR |

---

## 3. Strategi Backup & Restore (Daftar Periksa Wajib)

> **Catatan Kritis:** Backup PostgreSQL standar **TIDAK** membackup file biner di Supabase Storage (foto absensi/selfie, lampiran cuti/tiket CS, PDF slip gaji). Objek Storage wajib memiliki strategi ekspor/replikasi terpisah.

- **Pre-migration snapshot:** Ambil dump/snapshot Postgres sebelum menjalankan migrasi SQL apa pun di `STAGING` atau `PRODUCTION`.
- **Enkripsi backup:** Backup terenkripsi at-rest dan in-transit; kunci dekripsi disimpan terpisah dari repositori.
- **Uji restore berkala:** Lakukan restore minimal ke project/database `STAGING` yang bersih, lalu verifikasi:
  1. Jumlah baris tabel inti (`tenants`, `employees`, `attendance_records`, `payroll_runs`, `invoices`).
  2. Integritas FK & RLS (`0` kebijakan terbuka untuk `anon`, `USING (false)` untuk tabel internal).
  3. Aksesibilitas objek Storage & checksum dokumen sample.
- **Pencatatan:** Catat tanggal uji, durasi restore aktual (RTO aktual), selisih waktu data (RPO aktual), dan operator di `schema_migration_checks` / log audit internal.

---

## 4. Manajemen Insiden (`SEV-1` s.d. `SEV-4`)

| Level | Definisi | Target Ack | Kanal & Eskalasi |
|---|---|---|---|
| `SEV-1` | Outage total, kebocoran data lintas tenant, payroll/billing korup | ≤ 15 menit | Panggilan/on-call immediate, Incident Commander + Security Lead + Founder |
| `SEV-2` | Modul kritikal (auth, absensi, payroll) terdegradasi berat tanpa workaround | ≤ 60 menit | Tim Engineering + CS Lead, update pelanggan berkala |
| `SEV-3` | Gangguan parsial dengan workaround tersedia | ≤ 4 jam | Tiket internal engineering, jadwal perbaikan patch berikutnya |
| `SEV-4` | Bug minor / UX / kosmetik | ≤ 24 jam | Backlog sprint reguler |

Alur status insiden: `OPEN` → `CONTAINED` → `RECOVERING` → `RESOLVED` → `POST_INCIDENT_REVIEW`. Jangan gunakan istilah *no data loss* atau *fully recovered* sebelum bukti verifikasi tersedia.

---

## 5. Tata Kelola Biaya & Sumber Daya (Tanpa Asumsi Harga)

- **Tidak mencantumkan harga/kuota fiktif.** Periksa kuota terkini langsung di dashboard resmi penyedia (Supabase, email/push gateway, penyimpanan eksternal, CI/CD) sebelum mengaktifkan produksi.
- **Pengendalian query:** Gunakan pagination, index tenant/status (`idx_op_jobs_claimable`, `idx_op_health_component_time`), hindari `SELECT *` tanpa batas, dan batasi polling klien.
- **Pengendalian Storage:** Kompres foto selfie di perangkat, batasi ukuran upload lampiran/CSV, tetapkan retensi file sesuai kebijakan tenant & UU PDP.
- **Pengendalian Background Jobs:** Batasi `max_attempts` (default 5, maks 20), terapkan exponential backoff + dead-letter queue agar kegagalan permanen tidak memicu loop biaya tak terbatas.
- **Audit biaya bulanan:** Tinjau MAU, DB size, bandwidth egress, Edge Function invocations, dan ukuran Storage per tenant.

---

## 6. Kesiapan Operasional Keamanan

- **Rotasi rahasia:** Rotasi `SUPABASE_SERVICE_ROLE_KEY`, webhook secret payment gateway, dan kunci SMTP secara terjadwal atau segera setelah indikasi kebocoran.
- **Audit akses:** Tinjau keanggotaan `PLATFORM_SUPER_ADMIN`, akses dashboard Supabase, dan `support_access_grants` aktif (harus punya expiry & alasan terdokumentasi).
- **Regresi RLS:** Jalankan audit SQL otomatis pada setiap PR/migrasi baru: wajib `ENABLE ROW LEVEL SECURITY`, `DROP POLICY IF EXISTS` sebelum `CREATE POLICY`, larang `TO anon` pada tabel tenant/internal.
- **Sanitasi log:** Wajib lewat `SensitiveDataRedactor` sebelum mencatat error atau telemetry (menyamarkan JWT, Bearer token, `service_role`, password, nomor panjang ≥ 10 digit seperti NIK/NPWP/rekening/kartu).

---

## 7. Daftar 15 Runbook Operasional

### RB-01: Deployment Aplikasi Android
1. Pastikan branch rilis lulus `compile_applet`, unit test (`NexPhase10*`), dan audit SQL.
2. Verifikasi `versionCode` dinaikkan, `isDebugBuild=false`, dan `SUPABASE_URL`/`SUPABASE_ANON_KEY` menunjuk ke environment target (bukan `service_role`).
3. Uji smoke build rilis pada perangkat/emulator (login, dashboard, absensi, payroll preview, support). *(Catatan: `isMinifyEnabled=false` saat ini masih menjadi temuan hardening rilis — tambahkan aturan R8 dan uji sebelum mengaktifkan).*
4. Gunakan staged rollout bertahap (mis. 5% → 25% → 100%) di Play Console. Pantau crash & error rate sebelum memperluas.

### RB-02: Eksekusi Migrasi Database
1. Pastikan skrip bersifat additive & idempotent (`IF NOT EXISTS`, `DROP POLICY IF EXISTS` sebelum `CREATE POLICY`).
2. Ambil backup/snapshot DB sebelum eksekusi.
3. Jalankan migrasi terlebih dahulu di `STAGING` lalu jalankan uji RLS lintas-tenant & fungsi RPC.
4. Eksekusi di `PRODUCTION` pada jam rendah trafik, catat checksum SHA-256 & status ke `schema_migration_checks`.

### RB-03: Migrasi Database Gagal
1. Hentikan proses deployment lanjutan segera; jangan memaksa eksekusi ulang migrasi yang tidak idempotent.
2. Periksa pesan error PostgreSQL & transaksi terakhir (DDL PostgreSQL umumnya transaksional per statement/script).
3. Evaluasi apakah objek parsial terbentuk; jika perlu, jalankan bagian rollback manual di bagian bawah file migrasi setelah backup diverifikasi.
4. Perbaiki skrip, uji ulang di `STAGING` dari kondisi schema yang sama, baru jadwalkan ulang.

### RB-04: Pemulihan Database (Database Restore)
1. Buka insiden `SEV-1` dan bekukan penulisan berisiko (mode pemeliharaan / pause worker jobs).
2. Pilih titik restore/snapshot yang telah terverifikasi bersih.
3. Restore ke instance/project terisolasi terlebih dahulu (*never overwrite blind*).
4. Verifikasi jumlah baris, integritas FK, RLS, dan login akun uji.
5. Alihkan trafik / lakukan promosi DB, jalankan rekonsiliasi data yang masuk setelah titik snapshot (terutama absensi & pembayaran), lalu dokumentasikan RPO/RTO aktual.

### RB-05: Kegagalan Provisioning Tenant Baru
1. Periksa `operational_background_jobs` untuk `idempotency_key` provisioning terkait dan `last_error_redacted`.
2. Pastikan tidak ada record tenant yatim (*partial tenant*) di `tenants`, `memberships`, atau `subscriptions`.
3. Perbaiki akar masalah (konflik slug/email, timeout, atau kuota), lalu jalankan ulang menggunakan `idempotency_key` yang sama agar tidak terjadi duplikasi tenant.
4. Konfirmasi isolasi tenant baru sebelum menginformasikan Tenant Owner.

### RB-06: Gangguan Autentikasi (Auth Outage)
1. Periksa status layanan Supabase Auth dan snapshot `HEALTHY`/`DOWN` pada dependency check.
2. Pastikan perubahan konfigurasi OAuth / redirect URL / kunci anon tidak baru dilakukan.
3. Aktifkan komunikasi insiden (`SEV-1`/`SEV-2`); **jangan** menonaktifkan verifikasi token atau RLS sebagai workaround.
4. Pantau pemulihan login dan pastikan refresh token tidak memicu lonjakan retry (cek exponential backoff).

### RB-07: Kegagalan Sinkronisasi / Pencatatan Absensi
1. Periksa apakah antrean offline klien (`OfflineSyncQueueRepository`) menampung operasi `PENDING`/`FAILED` dengan `idempotencyKey`.
2. Verifikasi konektivitas, endpoint RPC, dan error validasi geofence/clock-skew.
3. Pastikan `deviceTimestampMs` dan `serverReceivedAtMs` tetap terpisah — jangan menimpa timestamp perangkat secara diam-diam.
4. Setelah backend pulih, biarkan retry terjadwal memproses antrean secara idempotent dan audit anomali absensi massal.

### RB-08: Kegagalan Perhitungan / Finalisasi Payroll
1. **Jangan** memaksa `FINALIZED`/transfer bank jika terdapat exception `CRITICAL` atau data absensi duplikat.
2. Identifikasi `run_id`, tenant terdampak, dan `correlation_id`.
3. Bekukan periode payroll (`status` tetap draft/review), periksa snapshot input absensi/lembur/PTKP/BPJS.
4. Perbaiki data/aturan, hitung ulang secara deterministik di staging bila perlu, lalu lakukan verifikasi ulang 4-mata (Payroll Maker → Checker/Approver).

### RB-09: Kegagalan Billing / Pembayaran Langganan
1. Periksa log webhook payment gateway, status invoice, dan `operational_background_jobs` bertipe billing/renewal.
2. Pastikan rekonsiliasi idempotent — **jangan** menagih ulang atau mengaktifkan status lunas tanpa bukti settlement resmi dari gateway.
3. Jika gagal sementara karena timeout gateway, jadwalkan retry sesuai backoff; jika permanen, pindahkan ke `DEAD_LETTER` dan eskalasi ke tim Finance.
4. Verifikasi entitlement tenant tetap mengikuti kebijakan grace period Phase 10D.

### RB-10: Gangguan Supabase Storage
1. Periksa error upload/signed-URL pada bucket privat (selfie, lampiran cuti/tiket, slip PDF).
2. Pastikan tidak ada bucket yang diubah menjadi `public` sebagai workaround (risiko UU PDP).
3. Jika outage dari sisi penyedia, tampilkan pesan degradasi ramah pengguna dan antrekan ulang upload non-kritis di sisi klien jika aman.
4. Setelah pulih, verifikasi signed URL TTL pendek dan akses lintas-tenant tetap ditolak.

### RB-11: Kegagalan Background Job / Penumpukan Dead-Letter
1. Kueri `operational_background_jobs` dengan `status = 'DEAD_LETTER'` dikelompokkan per `job_type` dan `tenant_id`.
2. Analisis `last_error_redacted` (pastikan tidak ada kredensial/PII).
3. Perbaiki bug/konfigurasi sumber kegagalan; jangan reset status massal sebelum akar masalah teratasi.
4. Re-enqueue pekerjaan terpilih secara terkontrol dengan `idempotency_key` dan pantau rasio keberhasilan.

### RB-12: Insiden Keamanan / Dugaan Kebocoran Data
1. Tetapkan `SEV-1` segera; aktifkan Incident Commander dan Security Lead.
2. **Containment:** cabut token/API key terdampak, nonaktifkan `support_access_grants` aktif yang mencurigakan, bekukan akun/tenant terkait jika diperlukan.
3. Simpan bukti audit log secara immutable (*read-only copy*), tentukan ruang lingkup tenant & jenis data pribadi (evaluasi kewajiban notifikasi UU 27/2022 PDP dalam tenggat waktu hukum bersama penasihat hukum).
4. Perbaiki celah (RLS/RBAC/secret leak), rotasi seluruh rahasia terkait, lakukan post-incident review tertulis.

### RB-13: Penangguhan Tenant (Tenant Suspension)
1. Pastikan dasar penangguhan valid & terdokumentasi (pelanggaran kebijakan, keamanan, atau kegagalan pembayaran melewati grace period).
2. Ubah status lifecycle tenant melalui RPC resmi berotorisasi `PLATFORM_SUPER_ADMIN` dengan `correlation_id` dan catatan audit.
3. Pastikan akses tulis/operasional dihentikan sesuai kebijakan tanpa menghapus data historis tenant (kecuali diminta proses penghapusan sah).
4. Kirim pemberitahuan resmi ke Tenant Owner mengenai alasan dan syarat pemulihan.

### RB-14: Ekspor Data Pelanggan (UU PDP / Offboarding)
1. Verifikasi identitas pemohon dan persetujuan Tenant Owner yang sah (catat di audit log).
2. Ekspor data **hanya** untuk `tenant_id` pemohon (verifikasi nol kebocoran baris lintas-tenant), termasuk metadata dan objek Storage milik tenant tersebut.
3. Enkripsi arsip ekspor, kirim melalui kanal privat dengan masa berlaku unduhan terbatas (signed URL/temporary link).
4. Konfirmasi penerimaan dan hapus salinan staging sementara sesuai kebijakan retensi.

### RB-15: Rollback Darurat (Emergency Rollback)
1. Deklarasikan `SEV-1`/`SEV-2` bila error rate, crash, atau kegagalan auth/payroll melonjak pasca rilis.
2. Hentikan staged rollout Android di Play Console; revert Edge Function / web ke versi stabil sebelumnya.
3. Untuk database, gunakan pendekatan *forward-fix* bila skema sudah menerima data baru; hanya jalankan skrip rollback destruktif jika backup pra-migrasi terverifikasi dan dampak kehilangan data disetujui.
4. Lakukan verifikasi smoke test & health check (`READINESS` + `BUSINESS`), pantau stabilitas minimal 60 menit sebelum menyatakan insiden `RECOVERING`/`RESOLVED`.
