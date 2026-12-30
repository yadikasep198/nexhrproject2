# NexHR — Phase 10J Go-Live Readiness & Launch Package

> **Status Rekomendasi Peluncuran Saat Ini:** **`NO-GO FOR COMMERCIAL PRODUCTION LAUNCH`** | **`READY FOR STAGING BOOTSTRAP`**  
> Dokumen ini **bukan** persetujuan untuk melakukan deployment produksi, publikasi Play Store, penagihan pelanggan, atau migrasi data pelanggan nyata. Seluruh status di bawah dibedakan secara jujur antara: `Verified`, `Implemented`, `Prepared`, `Pending`, `Blocked`, dan `Requires External Action`.

---

## 1. Final Pre-Launch Baseline (Berdasarkan Bukti Kode & Audit 10I)

| Domain / Kapabilitas | Status | Bukti Kode / Konfigurasi | Celah / Syarat Rilis |
|---|---|---|---|
| Aplikasi Android (6 Role Tenant: `UI-01`..`UI-06`) | `READY WITH CONDITIONS` | 17 modul `feature/*`, 6 shell di `NexAppRoot.kt`, `UI-07` dikecualikan, 276/276 unit & Compose test lulus | Mode preview aktif; HTTP/Room/WorkManager belum live (`build.gradle.kts`); `isMinifyEnabled=false`; belum diuji di device fisik |
| Platform Super Admin Web (`UI-07`) | `NOT READY` (`BLOCKED`) | Kontrak role & RPC DB ada; kode web terpisah tidak ada di repo ini | Wajib dibangun, diaudit, dan dideploy terpisah |
| Tenant-Facing Web Application | `NOT APPLICABLE` (`NOT IMPLEMENTED`) | NexHR menargetkan Android untuk tenant & Web untuk Platform Super Admin | Tidak diklaim ada |
| Supabase Project (Staging & Production) | `BLOCKED` (`REQUIRES EXTERNAL ACTION`) | `SupabaseRuntimeConfig.kt`, `.env.example` placeholder | Project live & Secrets belum diprovisioning |
| PostgreSQL Schema & Migrasi (22 File) | `READY WITH CONDITIONS` | 22 file SQL, 233 tabel, `42` `SECURITY DEFINER` (`0` tanpa `search_path`) | Urutan alfabetis `20261227_*` **gagal** bila dijalankan mentah — wajib ikuti **Urutan Topologis 10J**; eksekusi DB live `BLOCKED` |
| RLS Policies & Isolasi Tenant | `READY WITH CONDITIONS` | `233/233` tabel RLS aktif, `270` policy idempotent, `0` `TO anon` | Penetrasi multi-session Postgres live `BLOCKED` |
| Edge Functions (`nexhr-ai-gateway`) | `READY WITH CONDITIONS` | `app/supabase/functions/nexhr-ai-gateway/index.ts` (JWT + membership + injeksi + UU PDP PII + kuota) | Belum dideploy ke Supabase Edge Runtime; secret AI belum disetel |
| RPC Keamanan & Transaksional | `READY WITH CONDITIONS` | 42 fungsi `SECURITY DEFINER` + `SET search_path = public, auth` | Pengujian eksekusi Postgres live `BLOCKED` |
| Supabase Storage | `NOT READY` (`BLOCKED`) | Kebijakan privat terdokumentasi di SQL komentar & rule; belum ada bucket live | Bucket privat, MIME/size limit, signed URL TTL pendek & replikasi eksternal belum dibuat |
| Authentication & Session | `READY WITH CONDITIONS` | `SupabaseConfig.isSafePublishableKey` (API-24 safe), `allowBackup=false`, `cleartextTrafficPermitted=false` | Supabase Auth OAuth/Email, MFA admin & refresh live `BLOCKED` |
| Realtime | `NOT READY` (`BLOCKED`) | Kontrak domain ada; kanal Realtime Supabase live belum terhubung | Uji RLS Realtime & load `BLOCKED` |
| Background Jobs & Retry/DLQ | `READY WITH CONDITIONS` | `20261228_phase10h_operational_readiness.sql` + `InMemoryIdempotentJobRunner` teruji | Worker Edge Function & `pg_cron` live `BLOCKED` |
| Notifications (Email / Push) | `NOT READY` (`BLOCKED`) | Tabel `notifications` & deduplikasi domain ada | Gateway SMTP & FCM/Push belum dikonfigurasi |
| Subscription & Entitlements Engine | `READY WITH CONDITIONS` | State machine, rule & SQL Phase 10D lengkap | Enforcement server-side live `BLOCKED` |
| Billing & Automated Payment Collection | `NOT READY` (`BLOCKED`) | Kalkulasi `BigDecimal` invoice, pajak konfigurabel, grace period | **Belum ada payment gateway live** — dilarang simulasi lunas sebagai transaksi nyata |
| Customer Onboarding & Support | `READY WITH CONDITIONS` | 16 tahap onboarding, CSV parser RFC-4180, template CSV, 7-status tiket + isolasi `INTERNAL_NOTE` | Portal CS web internal & email notifikasi `BLOCKED` |
| Monitoring, Logging & Alerting | `NOT READY` (`BLOCKED`) | `StructuredRedactedLogger`, `HealthCheckEvaluator` lokal | Belum ada APM/Sentry/SIEM/Pager terpusat |
| Backup, Restore & DR | `NOT READY` (`BLOCKED`) | `PHASE10H_OPERATIONAL_RUNBOOKS.md` & target RPO/RTO usulan | Belum ada backup otomatis terverifikasi atau *restore drill* |
| CI/CD Pipeline | `NOT IMPLEMENTED` (`REQUIRES EXTERNAL ACTION`) | Tidak ada `.github/workflows` atau skrip deploy otomatis | Build/tes/audit masih manual via Gradle & Python |
| Automated Tests (Lokal JVM/Compose) | `READY` (`VERIFIED`) | 53 suite, **276/276 lulus** (`./gradlew :app:testDebugUnitTest`) + audit statis 22 SQL | Tes integrasi jaringan & Postgres live `BLOCKED` |

---

## 2. Production Environment Preparation & Configuration Checklist

### Pemisahan Environment
1. **Development (`LOCAL_DEV`):** Data sintetis / preview; dilarang mengarah ke host Supabase `PRODUCTION`.
2. **Testing (`AUTOMATED_TEST`):** JUnit/Robolectric/Compose/Python static audit; terisolasi penuh.
3. **Staging (`STAGING`):** Project Supabase terpisah + bucket privat terpisah + webhook sandbox terpisah; data sintetis mirip produksi (tanpa PII karyawan asli).
4. **Production (`PRODUCTION`):** Project Supabase khusus produksi; `isDebugBuild=false`, `isPreviewModeActive=false`, HTTPS wajib (`cleartextTrafficPermitted="false"`).

### Checklist Konfigurasi Produksi (`Pending / Requires External Action`)
- [ ] **Supabase Project Separation:** Buat 2 project terpisah (`nexhr-staging`, `nexhr-production`) di region optimal Indonesia (mis. Singapura `ap-southeast-1`, verifikasi ketersediaan saat provisioning).
- [ ] **Secrets & Env Vars:**
  - Klien Android: hanya `SUPABASE_URL` & `SUPABASE_ANON_KEY` (publishable key) via AI Studio Secrets / build environment aman. **DILARANG** menyematkan `service_role`, `AI_PROVIDER_API_KEY`, atau webhook secret di APK atau browser.
  - Server / Edge Functions (`Deno.env`): `SUPABASE_URL`, `SUPABASE_ANON_KEY`, `SUPABASE_SERVICE_ROLE_KEY` (hanya bila diperlukan oleh worker internal), `AI_PROVIDER_API_KEY`, `AI_PROVIDER_ENDPOINT`, `AI_PROVIDER_MODEL`.
- [ ] **Auth Config:** Aktifkan verifikasi email, kebijakan kata sandi kuat, pembatasan redirect URL resmi, dan MFA wajib untuk akun `PLATFORM_SUPER_ADMIN` / `TENANT_OWNER` di lingkungan produksi.
- [ ] **Storage Buckets:** Buat bucket privat (`attendance-selfies`, `leave-attachments`, `employee-documents`, `payslip-pdfs`, `support-attachments`), batasi MIME & ukuran file, terapkan path diawali `tenant_id/`, pakai signed URL berumur pendek.
- [ ] **Edge Function & Domain/Hosting:** Deploy `nexhr-ai-gateway` & worker billing/onboarding ke `STAGING` lalu `PRODUCTION`; konfigurasi domain khusus (`api.`, `admin.`) dengan TLS valid & pembatasan CORS (ubah `Access-Control-Allow-Origin: *` di Edge Function ke origin resmi saat domain web tersedia!).
- [ ] **Android HTTP/Room Wiring:** Aktifkan OkHttp/Retrofit + Room + WorkManager di `app/build.gradle.kts` dan ganti repositori preview sebelum pilot pelanggan nyata.

---

## 3. Database & Migration Readiness

### Peringatan Kritis Urutan Migrasi (`Verified Static Finding`)
Audit ketergantungan lintas 22 file di `app/supabase/migrations/` membuktikan bahwa **10 dari 22 file `20261227_*` gagal bila dijalankan berdasarkan urutan alfabetis** karena seluruh fase awal berbagi prefiks tanggal `20261227_`.

### Urutan Eksekusi Topologis Resmi (`0 unresolved forward dependencies`)
1. `20261227_inbox_profile_ui01f.sql` *(branches, departments, employees, notifications)*
2. `20261227_leave_management_ui01e.sql` *(leave_types, leave_policies, leave_requests)*
3. `20261227_supervisor_operations_ui02.sql` *(roles, permissions, memberships, audit_logs, attendance_records, `has_tenant_permission`)*
4. `20261227_tenant_owner_admin_ui06.sql` *(tenants, companies, subscription_plans + RLS, subscriptions, invoices, governance dasar)*
5. `20261227_manager_workforce_ui03.sql`
6. `20261227_hr_admin_manager_ui04.sql`
7. `20261227_payroll_finance_ui05.sql` *(payroll_periods, payroll_runs, payroll_run_items, payslips, salary_components)*
8. `20261227_regulatory_intelligence_ui09a.sql`
9. `20261227_payroll_explainability_09b.sql`
10. `20261227_workforce_intelligence_09c.sql`
11. `20261227_universal_workflow_09d.sql`
12. `20261227_ai_copilot_09e.sql`
13. `20261227_anomaly_fraud_detection_09f.sql`
14. `20261227_employee_experience_09g.sql`
15. `20261227_phase07_security_hardening.sql`
16. `20261227_phase10a_post_audit_remediation.sql`
17. `20261228_phase10c_tenant_lifecycle.sql`
18. `20261228_phase10d_subscription_billing.sql`
19. `20261228_phase10e_enterprise_governance.sql`
20. `20261228_phase10f_onboarding_support.sql`
21. `20261228_phase10g_indonesian_readiness.sql`
22. `20261228_phase10h_operational_readiness.sql`
23. `20261228_phase00_org_builder_foundation.sql`
24. `20261228_phase01_core_hr_lifecycle.sql`
25. `20261228_phase01a_unified_iam.sql`
26. `20261228_phase01b_auth_backend_completion.sql`
27. `20261229_phase02a_attendance_core_engine.sql`
28. `20261229_phase02b_gps_geofencing_engine.sql`
29. `20261229_phase02c_selfie_identity_verification.sql`
30. `20261229_phase02d_shift_time_tracking.sql`
31. `20261229_phase02e_late_early_absence_engine.sql`

### Checklist Pra-Migrasi, Pasca-Migrasi & Rollback
- **Pra-Migrasi:** Snapshot/dump DB terverifikasi; jalankan urutan 1–22 di `STAGING` kosong; jalankan audit SQL (`233/233` tabel RLS aktif, `0` unguarded policies, `0` `TO anon`).
- **Pasca-Migrasi:** Verifikasi jumlah tabel (`>= 233`), fungsi (`42 SECURITY DEFINER` punya `search_path`), uji CRUD lintas-tenant menggunakan 2 JWT tenant sintetis berbeda (harus ditolak RLS), catat checksum SHA-256 ke `schema_migration_checks`.
- **Strategi Rollback:** Gunakan *forward-fix* setelah data pelanggan masuk; skrip rollback destruktif dilarang tanpa persetujuan eksplisit & backup terverifikasi.

---

## 4. Security Go-Live Checklist & Sign-Off Template

| Kontrol Keamanan | Status Saat Ini | Syarat Sebelum Go-Live |
|---|---|---|
| Tidak ada `service_role` di klien (`SupabaseConfig.isSafePublishableKey` + grep) | `Verified` | Pertahankan gate CI/CD pada setiap PR |
| Enkripsi transport (`cleartextTrafficPermitted="false"`) & `allowBackup="false"` | `Verified` | Pertahankan di rilis |
| Isolasi RLS 233 tabel & 0 policy `TO anon` | `Implemented` (statis) / `Blocked` (live) | Wajib lulus uji penetrasi RLS multi-session di `STAGING` |
| Pemisahan mutlak `UI-07` Platform Super Admin dari Android | `Verified` (Android) / `Blocked` (Web) | Bangun Web Super Admin dengan Auth & MFA terpisah |
| Masking data sensitif (`rawAccountNumber`, `rawNpwp`, `SensitiveDataRedactor`) | `Verified` | Audit seluruh endpoint DTO live agar tidak mengirim field mentah |
| Otorisasi akses dukungan (`platform_support_access_grants` kedaluwarsa & audit) | `Implemented` (desain) / `Blocked` (live) | Wajib rekam persetujuan pelanggan sebelum CS mengakses data tenant |
| Edge Function CORS (`Access-Control-Allow-Origin`) | `Pending` (`*` di `nexhr-ai-gateway/index.ts`) | Batasi origin ke domain resmi sebelum peluncuran web |
| R8 Code Shrinking/Obfuscation (`isMinifyEnabled`) | `Not Ready` (`false` di `build.gradle.kts`) | Aktifkan `true` + uji build rilis penuh |

**Status Sign-Off Keamanan:** **`HOLD (BELUM DITANDATANGANI)`** — Menunggu bukti uji RLS live, pembatasan CORS, R8, dan Web Super Admin.

---

## 5. Subscription & Billing Launch Readiness

- **Status Koleksi Pembayaran Otomatis:** **`NOT READY` (`BLOCKED`)** — Tidak ada kredensial maupun integrasi payment gateway (Xendit/Midtrans/Stripe/lainnya) yang aktif di kode saat ini.
- **Aturan Wajib:** Dilarang mensimulasikan pembayaran sukses sebagai transaksi komersial nyata. Jangan mencantumkan tarif harga paket, tarif pajak PPN, atau biaya admin gateway secara fiktif — seluruh angka komersial harus diisi & disetujui resmi oleh pemilik bisnis di `subscription_plans` dan `billing_tax_configs`.
- **Opsi Fallback Penagihan Manual (Hanya Jika Disetujui Bisnis):**
  - Penerbitan faktur PDF internal berlabel jelas (*bukan e-Faktur DJP resmi*) + transfer bank manual + rekonsiliasi terverifikasi oleh Finance + aktivasi/perpanjangan paket lewat RPC berotorisasi (`rpc_transition_tenant_lifecycle` / workflow billing) dengan bukti transfer terlampir.
- **Kebijakan Siklus Hidup Komersial (Siap secara domain, menunggu persetujuan angka):** Paket & entitlement per modul, perhitungan seat pegawai aktif, masa percobaan (opsional), upgrade/downgrade, perpanjangan, gagal bayar → `PAST_DUE` → `GRACE_PERIOD` → `SUSPENDED`, reaktivasi, dan refund.

---

## 6. Customer Onboarding Launch Readiness (16 Tahap)

- **Alur 16 Tahap:** Minat & registrasi → pemilihan paket → data bisnis & verifikasi → provisioning tenant → aktivasi Tenant Owner → profil perusahaan → cabang & geofence → departemen/struktur organisasi *(fleksibel per tenant; template industri opsional)* → impor karyawan CSV → penetapan peran → jadwal & kebijakan kerja → uji absensi → validasi payroll → selesai onboarding → Go-Live.
- **Template Impor CSV Resmi:** Tersedia di `app/docs/PHASE10J_EMPLOYEE_IMPORT_TEMPLATE.csv` (header wajib: `employee_code,full_name,email,department,join_date`, mendukung quoted CSV RFC-4180, normalisasi kode uppercase & email lowercase, deduplikasi otomatis tanpa menjatuhkan baris gagal secara diam-diam).
- **Rencana Pelatihan & Serah Terima:** Sesi 1 (Tenant Owner & HR: struktur org, impor CSV, jadwal, peran), Sesi 2 (Supervisor & Manager: persetujuan & analitik), Sesi 3 (Payroll & Employee: absensi selfie/geofence & parallel run payroll) → penandatanganan Berita Acara Go-Live Pelanggan (Go-Live Confirmation).

---

## 7. Android Release Preparation (`UI-01` s.d. `UI-06`)

- **Identitas & Konfigurasi Saat Ini (`Verified`):**
  - `namespace = "com.example"`, `applicationId = "com.aistudio.nexhr.kpwzq"`, `minSdk = 24`, `targetSdk = 37`, `compileSdk = 37`, `versionCode = 1`, `versionName = "1.0"`.
  - Ikon adaptif & raster (`mdpi`..`xxxhdpi`) tersedia; `UI-07` tidak disertakan di Android.
  - Izin minimal: `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`, `CAMERA`.
- **Gap Rilis yang Wajib Ditutup Sebelum Play Store (`Pending / Not Ready`):**
  1. Hubungkan lapisan HTTP/Auth/Storage/Room+WorkManager (ganti repositori preview in-memory).
  2. Aktifkan `isMinifyEnabled = true` pada `release` + verifikasi aturan `proguard-rules.pro` pada build bertanda tangan.
  3. Siapkan `KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD` di pipeline rilis aman untuk menghasilkan `.aab` bertanda tangan (`Signed AAB Inventory: BELUM ADA`).
  4. Tambahkan `POST_NOTIFICATIONS` runtime flow (Android 13+) bila FCM/notifikasi push diaktifkan.
  5. Uji Device QA Matrix pada perangkat fisik minimum API 24 (Android 7), Android 12/13/14/15+ (kamera absensi, GPS geofence, offline queue, rotasi, TalkBack).
  6. Lengkapi Google Play Data Safety form, Kebijakan Privasi publik, screenshot, dan akun Play Console resmi.

---

## 8. Web Release Preparation
- **Platform Super Admin Web (`UI-07`):** **`NOT READY`** — Repositori terpisah belum tersedia di workspace ini. Wajib dibangun terpisah dengan domain sendiri (mis. `admin.<domain>`), HTTPS paksa, header keamanan (`CSP`, `HSTS`, `X-Frame-Options: DENY`, `Referrer-Policy`), MFA wajib, IP allowlist/VPN internal bila memungkinkan, serta mekanisme rollback artefak statis/SSR.
- **Tenant-Facing Web:** **`NOT APPLICABLE` (belum dikembangkan)**.

---

## 9. Customer Support Operations
- **Status:** **`PREPARED` (model operasional)** / **`BLOCKED` (kanal tiket live & tim CS eksternal)**.
- **Pembagian Tanggung Jawab (Role Placeholder):**
  - *L1 Technical & Access Support:* login, perangkat, kamera/GPS, reset akses sesuai verifikasi identitas Tenant Owner.
  - *HRIS Product & Onboarding Specialist:* struktur organisasi, impor CSV, kebijakan cuti/jadwal.
  - *Payroll Support:* penjelasan trace perhitungan (tanpa mengubah data payroll tanpa persetujuan pembuat/approver tenant).
  - *Finance/Billing Support:* faktur, bukti transfer manual, status grace period.
  - *Security / Incident Commander:* dugaan kebocoran data, penyalahgunaan akses, penonaktifan `support_access_grants`.
- **Catatan SLA:** Jangan memublikasikan SLA angka waktu respons komersial sebelum staf on-call & kanal resmi disetujui manajemen.

---

## 10. Operations & Monitoring Plan
- **Status:** **`NOT READY`** — Belum ada Sentry, Crashlytics, OpenTelemetry, Grafana, atau `pg_cron` aktif.
- **Setup Minimum Sebelum Pilot:** (1) Crash & error reporting Android (dengan `SensitiveDataRedactor`), (2) Log Edge Function & Postgres error tracking tanpa PII, (3) Alert kegagalan Auth, error rate API tinggi, penumpukan `DEAD_LETTER` di `operational_background_jobs`, kegagalan webhook pembayaran, dan lonjakan `security_events`.
- **Kejujuran Metrik:** `0` klaim uptime historis saat ini.

---

## 11. Backup & Disaster Recovery Plan
- **Status:** **`PREPARED` (prosedur di `PHASE10H_OPERATIONAL_RUNBOOKS.md`)** / **`BLOCKED` (backup & restore drill live)**.
- Backup Postgres **tidak** mencakup objek Supabase Storage — replikasi/ekspor bucket privat wajib dikonfigurasi terpisah.
- Backup tidak dianggap terverifikasi sampai *restore drill* ke project `STAGING` bersih sukses dan hasilnya dicatat (RTO/RPO aktual).

---

## 12. Legal & Business Launch Readiness — Indonesia

| Kategori | Item | Status |
|---|---|---|
| Kontrol Teknis Terimplementasi | Masking NIK/NPWP/Rekening, `allowBackup=false`, `cleartext=false`, isolasi RLS per tenant (desain SQL), tabel `retention_policies` & `privacy_requests`, disclaimer faktur & template | `Implemented` (lokal/SQL) |
| Dokumen Operasional Disiapkan | Runbook ekspor data pelanggan (`RB-14`), insiden UU PDP (`RB-12`), disclaimer kontrak kerja & regulasi | `Prepared` |
| Prasyarat Bisnis & Legal Wajib Review Profesional | Pendirian PT/Badan Usaha, **NIB**, **NPWP & PKP/PPN**, Terms of Service, Privacy Policy, Data Processing Agreement (DPA / UU 27/2022 PDP), Perjanjian Kerja/Kebijakan Ketenagakerjaan (UU 13/2003 jo. UU 6/2023), kepatuhan pajak **PPh 21 TER / BPJS**, mekanisme **e-Faktur**, kebijakan harga & refund | `Pending` (`Requires External Legal/Tax Review`) |

> **Pernyataan Jujur:** NexHR **belum** memiliki sertifikasi kepatuhan hukum/pajak dan belum meninjau dokumen hukum final dengan konsultan hukum/pajak Indonesia.

---

## 13. Pilot Customer Launch Plan
- **Syarat Masuk Pilot:** Staging & Production live teruji, Web Super Admin minimum operasional siap, mode preview diganti backend live, backup & restore drill lulus 1x.
- **Tahap Uji Data:** Gunakan **data sintetis** terlebih dahulu; data karyawan asli hanya boleh diproses setelah Tenant Pilot menandatangani perjanjian pilot + DPA + persetujuan tertulis.
- **Ruang Lingkup Pilot (disarankan 1–3 perusahaan ramah, mis. 2–4 minggu):** Provisioning → impor CSV → uji absensi GPS/selfie harian → uji cuti & approval berjenjang → **Payroll Parallel Run** (membandingkan hasil NexHR dengan sistem payroll eksisting pelanggan sebelum pemakaian tunggal).
- **Exit Criteria Pilot:** `0` isu `CRITICAL`, kebocoran lintas-tenant = `0`, deviasi payroll dapat dijelaskan/diselesaikan bersama tim Finance pelanggan, dan seluruh bug `MAJOR` punya solusi atau mitigasi disetujui.

---

## 14. Commercial Rollout Strategy (4 Tahap Tanpa Otomatisasi Buta)
1. **Stage 1 — Internal Readiness:** Tutup seluruh blocker kode/infra/keamanan, latih CS & operasi, lakukan simulasi insiden (`RB-01`..`RB-15`).
2. **Stage 2 — Controlled Pilot:** 1–3 tenant pilot dengan pemantauan harian & parallel payroll.
3. **Stage 3 — Limited Commercial Availability:** Pembukaan terkontrol untuk paket komersial yang disetujui (kapasitas onboarding sesuai kapasitas tim CS/implementasi).
4. **Stage 4 — General Availability:** Akuisisi luas setelah payment gateway otomatis, APM terpusat, backup teruji, dan kapasitas support stabil.
*(Perpindahan antar-tahap memerlukan tanda tangan gerbang persetujuan tertulis, bukan otomatis).*

---

## 15. Incident Response & Rollback Playbook
Terhubung langsung ke **RB-01 s.d. RB-15** di `app/docs/PHASE10H_OPERATIONAL_RUNBOOKS.md` mencakup seluruh 11 skenario: outage aplikasi, outage DB, kebocoran data tenant (`SEV-1`), kegagalan auth, error payroll (`RB-08`), error billing (`RB-09`), kegagalan webhook (`RB-09`/`RB-11`), outage Storage (`RB-10`), korupsi data (`RB-04`), gagal deploy (`RB-01`/`RB-03`/`RB-15`), dan akses tidak sah (`RB-12`).

---

## 16. Responsibility Matrix (Role Placeholders — Tanpa Nama Fiktif)

| Fungsi | Pemilik Utama (Role Placeholder) | Pendukung / Persetujuan |
|---|---|---|
| Keputusan Go/No-Go & Prioritas Produk | `[Product Owner / Founder]` | `[Security Lead]`, `[Legal Advisor]` |
| Rilis APK/AAB Android & R8 | `[Android Engineering Lead]` | `[QA Lead]` |
| Web Platform Super Admin | `[Web Engineering Lead]` | `[Security Lead]` |
| Migrasi DB, RLS, Edge Functions & Backup | `[Backend / Supabase Lead]` | `[Operations Lead]` |
| Audit Keamanan & Sign-Off | `[Security Lead]` | `[Product Owner]` |
| Pengujian Regresi, UAT & Device Matrix | `[QA Lead]` | `[Android/Web Lead]` |
| Pemantauan, Incident Commander & Restore Drill | `[Operations / SRE Lead]` | `[Backend Lead]` |
| Onboarding, Tiket & Eskalasi Pelanggan | `[Customer Success / Support Lead]` | `[Product Owner]` |
| Harga Paket, Faktur & Rekonsiliasi Pembayaran | `[Finance / Billing Lead]` | `[Product Owner]` |
| Kontrak, DPA, UU PDP & Kepatuhan Ketenagakerjaan/Pajak | `[Legal & Tax Compliance Advisor]` | `[Product Owner]` |

---

## 17. Go / No-Go Decision Checklist & Rekomendasi Akhir

| Kriteria Wajib GO | Status | Keputusan |
|---|---|---|
| Tidak ada defect `CRITICAL` terbuka di kode/SQL | `PASS` (`F-10I-01` teratasi) | Terpenuhi untuk kode lokal |
| Isolasi tenant terverifikasi pada backend live | `BLOCKED` | **NO-GO** |
| Auth, MFA & RBAC live terverifikasi (termasuk Web Super Admin) | `NOT READY` / `BLOCKED` | **NO-GO** |
| Integritas payroll (kode + review konsultan pajak/hukum) | `PARTIAL` (kode OK, legal review belum) | **NO-GO** |
| Billing & payment collection siap | `NOT READY` (gateway belum ada) | **NO-GO** |
| Onboarding & Support operasional siap | `READY WITH CONDITIONS` (CS web & email belum) | **NO-GO** |
| Backup, restore drill & monitoring terpusat teruji | `NOT READY` / `BLOCKED` | **NO-GO** |
| Environment produksi terverifikasi & Security Sign-Off | `BLOCKED` | **NO-GO** |
| Prasyarat hukum & bisnis Indonesia ditinjau | `PENDING` | **NO-GO** |
| Artefak rilis Android (AAB R8) & Web divalidasi | `NOT READY` | **NO-GO** |

### KEPUTUSAN RESMI PHASE 10J: **`NO-GO FOR COMMERCIAL PRODUCTION LAUNCH`** | **`GO FOR STAGE-1 INTERNAL INFRASTRUCTURE & STAGING BOOTSTRAP`**
NexHR **belum diluncurkan**. Langkah sah berikutnya setelah persetujuan Anda adalah memulai **Stage 1 (Staging Bootstrap)**: provisioning project Supabase `STAGING`, eksekusi 22 migrasi sesuai urutan topologis Section 3, pembangunan Web Platform Super Admin, dan koneksi layer live Android sebelum uji pilot.
