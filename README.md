# GpTMax — Local-first AI Coding Studio for Android

[![Android build](https://github.com/tibatechapp-ship-it/GpTMax/actions/workflows/android-build.yml/badge.svg)](https://github.com/tibatechapp-ship-it/GpTMax/actions/workflows/android-build.yml)
[![Repository quality](https://github.com/tibatechapp-ship-it/GpTMax/actions/workflows/repository-quality.yml/badge.svg)](https://github.com/tibatechapp-ship-it/GpTMax/actions/workflows/repository-quality.yml)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)
![Platform](https://img.shields.io/badge/platform-Android%208%2B%20arm64-3ddc84)
![Stage](https://img.shields.io/badge/stage-0.1.0--alpha-orange)

<p align="center"><b>استوديو برمجة ذكي يعمل محلياً على هاتفك — بخصوصيتك الكاملة</b></p>

GpTMax runs an AI coding studio entirely on your Android phone: on-device GGUF inference via llama.cpp (JNI, arm64), an agent loop with a human approval gate and a durable rollback journal, and an optional bring-your-own-key cloud bridge. Your code and your prompts stay on the device.

---

## بالعربية

هذا هو التطبيق الكامل وفق استراتيجية التطوير المعتمدة (Android local-first + جسر سحابي BYOK اختياري).

### ما الذي يعمل في هذا الإصدار؟

| المكوّن | الحالة | الملفات |
|---|---|---|
| واجهة Compose كاملة (5 شاشات، RTL، عربي/إنجليزي) | جاهزة | `ui/` |
| محرك استدلال محلي عبر JNI + llama.cpp (بث تدفقي، إيقاف تعاوني) | جاهزة | `cpp/gptmax_jni.cpp`، `bridge/` |
| حلقة الوكيل: تخطيط → جمع سياق → تنفيذ → تحقق → بوابة موافقة بشرية | جاهزة | `core/agent/` |
| أدوات الوكيل: list_dir / read_file / write_file / patch_file / delete_file / grep / run_command (sandbox) / finish | جاهزة | `core/agent/ToolRegistry.kt` |
| بوابة القدرات المركزية fail-closed (كل أداة تُصنّف؛ المجهول يُحظر دائماً) | جاهزة | `core/agent/CapabilityClassifier.kt` |
| دفتر تراجع دائم (نسخة كاملة قبل كل كتابة) + استئناف تشغيل موثوق | جاهزة | `core/agent/WriteJournal.kt`، `RunResumeStore.kt` |
| جسر سحابي BYOK (متوافق OpenAI): GLM Coding Plan / GitHub Models / DeepSeek / OpenRouter / Ollama | جاهزة | `core/router/CloudBridge.kt` |
| كتالوج نماذج GGUF + تنزيلات متحقق منها بـ SHA-256 (Qwen2.5-Coder، SmolLM2) | جاهزة | `data/repo/ModelRepository.kt` |
| مساحة عمل SAF آمنة (مجلد مشروع واحد، بدون أذونات تخزين واسعة) | جاهزة | `data/repo/WorkspaceRepository.kt` |
| تخزين Room (محادثات + عمليات الوكيل) وإعدادات DataStore | جاهزة | `data/db/`، `data/settings/` |

### دعم المنصات

| المنصة | الحالة |
|---|---|
| Android 8.0+ (arm64، تثبيت مباشر APK) | جاهز — CI يبني APK على كل دفعة |
| Google Play | جاهز تقنياً — يتبقى إجراءات Console (التوقيع، القائمة، الاختبار المغلق)؛ انظر `docs/PLAY-RELEASE.md` |
| Apple (iOS/macOS) | غير مدعوم — لا توجد شيفرة iOS؛ التفاصيل في تقييم المنصات |
| Linux سطح المكتب | النواة C++ تُبنى وتُختبر على Linux في CI؛ لا توجد واجهة سطح مكتب |
| Termux | llama.cpp يُبنى تحت Termux؛ تطبيق Android نفسه لا يعمل داخل Termux |

التفصيل الكامل في [docs/PLATFORM-READINESS.md](docs/PLATFORM-READINESS.md).

### البدء السريع (مطوّر)

1. افتح المجلد في Android Studio (Ladybug+) وانتظر مزامنة Gradle.
2. أضف llama.cpp وفق `app/src/main/cpp/VENDOR.md` (أمر واحد).
3. شغّل على جهاز arm64 (Android 8.0+).
4. تبويب **النماذج** → نزّل نموذجاً متحققاً منه بـ SHA-256 → **Load**.
5. تبويب **الإعدادات** → اختر مجلد مشروع → (اختياري) أضف مفتاح BYOK للسحابة.
6. جرّب المحادثة أو أنجز مهمة عبر تبويب **الوكيل** — كل كتابة ملف تمر عبر بوابة موافقتك مع معاينة diff ودفتر تراجع.

**لا تملك بيئة محلية؟** ادفع إلى GitHub — العملاء المدمجة (`.github/workflows/android-build.yml`) تُورّد llama.cpp، وتبني APK وتخزّنه كـ artifact قابل للتنزيل على كل دفعة.

ملاحظة: `gradle/wrapper/gradle-wrapper.jar` مُتعقّب في المستودع (صُحّح هذا السطر في مراجعة 2026-12-06)؛ الاستنساخ يعمل مباشرة عبر `./gradlew`.

### فهرس الوثائق

| الوثيقة | المحتوى |
|---|---|
| `docs/PLATFORM-READINESS.md` | تقييم جاهزية المنصات (Play / Apple / Android / Linux / Termux) |
| `docs/PLAY-RELEASE.md` | قائمة النشر على Google Play وإجابات Data Safety |
| `docs/architecture.md` و`docs/ARCHITECTURE.md` | المعمارية ومخطط الوكيل |
| `docs/quality-gates.md` | بوابات الجودة الهندسية |
| `docs/threat-model.md` | نموذج التهديد وحدود الأمان |
| `docs/BUILD.md` | البناء والتوريد |
| `docs/MODELS.md` | كتالوج النماذج والتكميم |
| `docs/m1-implementation.md` | ملاحظات تنفيذ محرك الاستدلال |
| `docs/decision-records/` | سجلات القرارات الهندسية |
| `CHANGELOG.md` | سجل التغييرات |

### حدود معروفة

- مصفوفة الأجهزة صغيرة: بوابة المحاكي في CI تعمل على x86_64، ودفتر اختبار جهاز ARM64 الحقيقي (`docs/m1-device-validation.md`) بانتظار تشغيل موثّق على جهاز فعلي.
- `versionName` لا يزال `0.1.0-alpha` — يُرفع قبل فتح الاختبار المغلق وفق `docs/PLAY-RELEASE.md`.

---

## In English

Complete Android implementation of the **local-first AI coding studio**: inference runs on-device through llama.cpp (JNI, arm64) with Qwen2.5-Coder GGUF quantized models; heavier planning/validation steps route through an optional **BYOK** cloud bridge (OpenAI-compatible: GLM Coding Plan, GitHub Models, DeepSeek, OpenRouter, or an Ollama PC on your LAN). Every workspace mutation passes a human approval gate with a diff preview and a durable rollback journal.

```
Jetpack Compose (Material 3, RTL, ar/en)
        │
   Agent loop: Plan → Context → Act → Validate → [approval gate]
        │                              │
 InferenceRouter ──────┬────── LocalEngine (JNI/llama.cpp, ChatML, GGUF Q4_K_M)
                       └────── CloudBridge (BYOK, SSE streaming)
        │
 Room (chat + runs) · DataStore (keys/prefs) · SAF workspace
```

### What works in this release

| Component | Status | Files |
|---|---|---|
| Full Compose UI (5 screens, RTL, ar/en) | Ready | `ui/` |
| On-device inference: JNI + llama.cpp (streaming, cooperative stop) | Ready | `cpp/gptmax_jni.cpp`, `bridge/` |
| Agent loop: plan → context → act → validate → human approval gate | Ready | `core/agent/` |
| Agent tools: list_dir / read_file / write_file / patch_file / delete_file / grep / run_command (sandboxed) / finish | Ready | `core/agent/ToolRegistry.kt` |
| Central fail-closed capability gate (every tool classified; UNKNOWN always gated) | Ready | `core/agent/CapabilityClassifier.kt` |
| Durable rollback journal + resumable runs across process death | Ready | `core/agent/WriteJournal.kt`, `RunResumeStore.kt` |
| BYOK cloud bridge (OpenAI-compatible): GLM Coding Plan / GitHub Models / DeepSeek / OpenRouter / Ollama | Ready | `core/router/CloudBridge.kt` |
| GGUF model catalog + SHA-256-verified downloads (Qwen2.5-Coder, SmolLM2) | Ready | `data/repo/ModelRepository.kt` |
| Safe SAF workspace (one project folder, no broad storage permissions) | Ready | `data/repo/WorkspaceRepository.kt` |
| Room storage (chat + runs) and DataStore settings | Ready | `data/db/`, `data/settings/` |

### Platform support

| Platform | Status |
|---|---|
| Android 8.0+ (arm64, direct APK install) | Ready — CI builds an APK on every push |
| Google Play | Technically ready — Console operations pending (signing, listing, closed testing); see `docs/PLAY-RELEASE.md` |
| Apple (iOS/macOS) | Not supported — no iOS codebase; see the platform assessment |
| Linux desktop | Native C++ core builds and tests on Linux in CI; no desktop UI |
| Termux | llama.cpp builds under Termux; the Android app itself cannot run inside Termux |

Full assessment: [docs/PLATFORM-READINESS.md](docs/PLATFORM-READINESS.md).

### Quick start (developer)

1. Open the folder in Android Studio (Ladybug+) and let Gradle sync.
2. Vendor llama.cpp per `app/src/main/cpp/VENDOR.md` (one command).
3. Run on an arm64 device (Android 8.0+).
4. **Models** tab → download a SHA-256-verified model → **Load**.
5. **Settings** tab → pick a project folder → (optional) add a BYOK cloud key.
6. Chat, or run a task via the **Agent** tab — every file write crosses your approval gate with a diff preview and journal rollback.

No local toolchain? Push to GitHub — the bundled workflow (`.github/workflows/android-build.yml`) vendors llama.cpp, builds the APK and uploads it as a downloadable artifact on every push.

Note: `gradle/wrapper/gradle-wrapper.jar` IS tracked (2026-12-06 review corrected this line); cloning works out of the box with `./gradlew`.

### Documentation index

| Document | Contents |
|---|---|
| `docs/PLATFORM-READINESS.md` | Multi-platform readiness assessment (Play / Apple / Android / Linux / Termux) |
| `docs/PLAY-RELEASE.md` | Google Play release checklist and Data Safety answers |
| `docs/architecture.md`, `docs/ARCHITECTURE.md` | Architecture and agent-loop diagram |
| `docs/quality-gates.md` | Engineering quality gates |
| `docs/threat-model.md` | Threat model and security boundaries |
| `docs/BUILD.md` | Building and vendoring |
| `docs/MODELS.md` | Model catalog and quantization guidance |
| `docs/m1-implementation.md` | Inference engine implementation notes |
| `docs/decision-records/` | Architecture decision records |
| `CHANGELOG.md` | Notable changes |

### Known limitations

- Small device matrix: the CI emulator gate runs x86_64; the ARM64 physical-device smoke runbook (`docs/m1-device-validation.md`) awaits a documented physical-device run.
- `versionName` is still `0.1.0-alpha` — bumped before opening closed testing per `docs/PLAY-RELEASE.md`.

---

## License

MIT — see [LICENSE](LICENSE). The vendored llama.cpp keeps its own MIT license; base-model licenses apply to each GGUF you download.
