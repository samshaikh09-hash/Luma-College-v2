# Luma College — Standalone Offline Academic Companion

**Luma College** (`io.github.impostor343.lumacollege`) is a focused, 100% offline Android app built with **Kotlin**, **Jetpack Compose (Material 3)**, **Room**, **DataStore**, and **Android Home-Screen Widgets** — dedicated strictly to college academics, attendance tracking, exam planning, and Study Vault workflows.

## Features

- **Home Dashboard**: Unified academic command hub with a midnight-navy attendance hero card (live target marker, safe-skip & recovery math, semester progress bar), live/ongoing lecture card with 1-tap attendance marking, interactive **What-If Skip Simulator**, **Weekly Lecture Load & Vault Readiness**, battery-friendly **Study Focus Timer**, **Attendance Goal Calculator**, quick action tiles (including **Widgets**), and upcoming **college-only** exams & deadlines.
- **Timetable**: Weekly pastel grid overview, day-by-day lecture strip, quick inline `Attended / Absent / Cancel` marking, room/faculty details, and post-lecture attendance prompts.
- **Subjects & Study Vault**: Multi-semester manager, search & status filters (`Below Target`, `Near Target`, `Safe`), Smart Bunk planner, manual attendance overrides, chapters & notes/PDF attachments, question bank with CO tags, flashcards, and revision tracking.
- **Exams & Planner**: Custom exam checklists linked to chapters and practice/revision topics, live exam countdowns, Revision Mode timer, and the **Exam Papers Hub** (predicted papers, actual paper reviews, and PDF generation).
- **Results**: Semester-wise results tracking, SGPA/CGPA calculations, and internal marks breakdown.
- **AI Import Assistant**: Offline schema-driven prompt generator and JSON/CSV/table paste & file importer with validation preview, duplicate detection, and batch management.
- **College Home-Screen Widgets**:
  1. **Attendance Widget** — live overall percentage and safe-skip status.
  2. **Next Lecture Widget** — upcoming lecture time, room, and quick tap actions.
  3. **Exam Countdown Widget** — nearest upcoming college exams and days remaining.
  4. **College Agenda Widget** — scrollable college-only lectures, exams, and deadlines.
- **Auto-Sync with Main Luma App**: Signature-verified offline `ContentProvider` bridge (`io.github.impostor343.luma.collegesync`) plus JSON import/export fallback for 2-way sync without requiring internet access.
- **Settings & Security**: Theme mode (Light / Dark / System), accent palettes, typography & scaling controls, reduced motion, post-lecture reminders, optional app lock, data integrity checker, and backward-compatible JSON backup/restore (`ignoreUnknownKeys = true`).

## Building APKs with GitHub Actions

The workflow in `.github/workflows/android.yml` builds the **Luma College** APK on push and publishes it directly to **GitHub Releases** (avoiding Actions artifact storage limits).

- **Application ID**: `io.github.impostor343.lumacollege` (shares signing keystore with main Luma for signature-verified offline sync).
- **Local Verification**:
  ```bash
  ./gradlew compileDebugKotlin testDebugUnitTest --no-daemon
  ```
