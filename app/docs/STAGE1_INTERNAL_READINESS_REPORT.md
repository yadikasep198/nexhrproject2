# NexHR — Stage 1 Internal Readiness & Staging Bootstrap Report

> **Ruang Lingkup Stage 1 (dari Phase 10J):** Validasi internal akhir, bootstrap skrip migrasi `STAGING`, hardening artefak repositori, kesiapan pelatihan support/operasi, dan latihan respons insiden (*tabletop rehearsal*).  
> **Peringatan Kejujuran:** Lingkungan ini tidak memiliki akses ke project Supabase live, Play Console, atau repositori Web Platform Super Admin eksternal. Langkah infrastruktur live tetap berstatus **`BLOCKED / REQUIRES EXTERNAL ACTION`**.

---

## 1. Deliverables Stage 1 yang Selesai di Repositori
1. **`app/supabase/stage1_run_migrations.sh`** *(baru)*
   - Menjalankan seluruh **22 migrasi SQL** sesuai **Urutan Topologis Phase 10J** (mencegah kegagalan 10 file `20261227_*` akibat pengurutan alfabetis), dengan `ON_ERROR_STOP=1` dan `--single-transaction`, mencatat checksum SHA-256 ke `public.schema_migration_checks`, serta menolak eksekusi `PRODUCTION` tanpa `CONFIRM_PRODUCTION_MIGRATION=YES`.
2. **`app/supabase/stage1_verify_staging.sql`** *(baru)*
   - Kueri verifikasi Postgres pasca-migrasi: memastikan **100% tabel `public` mengaktifkan RLS**, **0 policy untuk `anon`**, **100% fungsi `SECURITY DEFINER` mengunci `search_path`**, dan seluruh tabel operasional internal menolak pembacaan klien (`USING (false)`).
3. **`app/supabase/.env.edge-functions.example`** *(baru)*
   - Template rahasia khusus server Edge Functions terpisah total dari `.env` Android (`SUPABASE_SERVICE_ROLE_KEY`, `AI_PROVIDER_API_KEY`, `ALLOWED_CORS_ORIGINS`, `APP_ENVIRONMENT`).
4. **`app/supabase/functions/nexhr-ai-gateway/index.ts`** *(diperkeras)*
   - Mengganti wildcard `Access-Control-Allow-Origin: *` menjadi `buildCorsHeaders(req)` berbasis `ALLOWED_CORS_ORIGINS` dan *fail-closed* saat `APP_ENVIRONMENT=PRODUCTION`.
5. **`app/build.gradle.kts` & `app/proguard-rules.pro`** *(dirapikan)*
   - Mengomentari `implementation(platform(libs.firebase.bom))` yang tidak terpakai (`F-10I-05`) tanpa mengubah `signingConfigs`, serta menambahkan keep rules R8 untuk `core.reliability`, `core.localization`, dan coroutines.
6. **`app/src/main/java/com/example/core/reliability/Stage1Readiness.kt`** *(baru)*
   - `Stage1ReadinessChecker` (evaluasi jujur gerbang kesiapan klien) & `Stage1IncidentRehearsalRunner` (evaluasi latihan insiden terhadap `RB-01..RB-15`).
7. **`app/src/test/java/com/example/NexStage1ReadinessTest.kt`** *(baru)*
   - Menguji seluruh skrip Stage 1, hardening CORS Edge Function, `Stage1ReadinessChecker`, dan simulasi latihan insiden `SEV-1`/`SEV-2`.

---

## 2. Checklist Eksekusi Stage 1 (Operator Eksternal)

| # | Tugas Stage 1 | Status | Catatan / Langkah Operator |
|---|---|---|---|
| 1 | Siapkan skrip bootstrap topologis & verifikasi SQL | **DONE (In-Repo)** | Jalankan `DATABASE_URL=... APP_ENVIRONMENT=STAGING bash app/supabase/stage1_run_migrations.sh` |
| 2 | Hardening CORS Edge Function AI Gateway & R8 rules | **DONE (In-Repo)** | Set `ALLOWED_CORS_ORIGINS` & secrets di Supabase Dashboard saat deploy |
| 3 | Pembersihan BOM unused (`firebase-bom`) | **DONE (In-Repo)** | Divalidasi `compile_applet` & `./gradlew :app:testDebugUnitTest` |
| 4 | Latihan respons insiden (tabletop `SEV-1`/`SEV-2` otomatis) | **DONE (Simulated Local)** | Teruji di `NexStage1ReadinessTest` terhadap `RB-04`, `RB-08`, `RB-09`, `RB-12` |
| 5 | Provisioning project Supabase `STAGING` & eksekusi skrip #1 | **BLOCKED (External)** | Membutuhkan akun & kredensial Supabase `STAGING` |
| 6 | Uji penetrasi RLS multi-tenant & Storage bucket privat di `STAGING` | **BLOCKED (External)** | Jalankan setelah tugas #5 dengan 2 akun tenant uji sintetis |
| 7 | Implementasi klien HTTP/Auth/Room+WorkManager Android live | **NOT STARTED (External Infra Dep)** | Aktifkan `okhttp`/`retrofit`/`room`/`datastore` setelah URL `STAGING` siap |
| 8 | Pembangunan Web Platform Super Admin (`UI-07`) & setup APM/backup | **BLOCKED (External Repo)** | Di luar repositori Android ini |

---

## 3. Gerbang Masuk ke Stage 2 (Controlled Pilot)
Stage 1 **belum selesai di sisi infrastruktur live** sampai tugas `#5` s.d. `#8` berstatus `DONE` serta 1x *restore drill* di `STAGING` terdokumentasi. Jangan lanjut ke **Stage 2 (Controlled Pilot)** sebelum seluruh syarat tersebut terpenuhi.
