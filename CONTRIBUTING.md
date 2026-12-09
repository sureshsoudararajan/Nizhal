# Contributing to Nizhal

Thank you for contributing to **Nizhal**! Every improvement keeps the app fast, respectful of device storage, completely offline, and thoughtfully crafted in both **English** and **Tamil (தமிழ்)**.

---

## Development Setup

### Prerequisites
- **JDK:** Java 21 (Temurin or OpenJDK 21)
- **Gradle Wrapper:** `9.9.3` (`./gradlew`)
- **Android SDK:** Compile & Target SDK `37` (`minorApiLevel = 2`), Minimum SDK `26`
- **Android Studio:** Ladybug / Meerkat or newer with Kotlin `2.4.21` / AGP `9.5.3` support

### Verification Commands

Before submitting any pull request, make sure unit tests, build, i18n parity, and lint/static checks pass locally:

```bash
# Run EN/TA localization parity & literal checks
python3 scripts/check_i18n.py

# Run all unit test suites & security coverage gate
./gradlew testDebugUnitTest :core:security:jacocoTestDebugUnitTestCoverageVerification

# Run Detekt, ktlint, Android Lint & build debug APK
./gradlew detekt ktlintCheck lint :app:assembleDebug
```

> [!TIP]
> On memory-constrained machines (under 8 GiB RAM), pass `--no-daemon --max-workers=1 -Dorg.gradle.jvmargs="-Xmx1792m -XX:MaxMetaspaceSize=448m -XX:+UseG1GC"` to keep Gradle memory bounded.

---

## Project Conventions

### Architecture
- Modular Clean Architecture across `:app`, `:core:*`, and `:feature:*` (`settings.gradle.kts`).
- Keep UI stateless in Jetpack Compose (`feature:*`) and business/media/crypto state inside ViewModels & `:core:*` repositories/managers.
- Preserve **zero `INTERNET` permission** — never add network libraries, telemetry, or analytics dependencies.

### UI & Styling
- Use Material 3 color tokens and `LocalNizhalColors.current` so every screen looks right across `SYSTEM`, `LIGHT`, `DARK`, OLED `AMOLED`, and `CUSTOM` wheel themes + all **18 `ColorPreset`** options.
- Add `contentDescription` for interactive icons and preserve Reduced Animations accessibility support (`LocalNizhalColors.current.reduceAnimations`).

### Strings & Bilingual Localization
- **Never hardcode user-facing copy** inside composables or ViewModels.
- Add English resources in [core/ui/src/main/res/values/strings_v2.xml](core/ui/src/main/res/values/strings_v2.xml) and matching Tamil translations in [core/ui/src/main/res/values-ta/strings_v2.xml](core/ui/src/main/res/values-ta/strings_v2.xml).

### Git & Secrets Hygiene
- **Never commit** `.keystore`, `.jks`, `keystore.properties`, `*-base64.txt`, or built `.apk` files (all excluded via [.gitignore](.gitignore)).
- Keep security architecture and threat model docs ([docs/VAULT_CRYPTO_ARCHITECTURE.md](docs/VAULT_CRYPTO_ARCHITECTURE.md), [docs/DECOY_PIN_DESIGN.md](docs/DECOY_PIN_DESIGN.md), [SECURITY.md](SECURITY.md)) in sync with vault or lock-store changes.
- Follow Conventional Commits (e.g., `feat:`, `fix:`, `docs:`, `refactor:`, `test:`, `chore:`).

---

## Pull Request Process

1. Fork [sureshsoudararajan/Nizhal](https://github.com/sureshsoudararajan/Nizhal) and create a focused feature/fix branch from `main`.
2. Add or update unit tests in the relevant module (`src/test/`).
3. Run `./gradlew testDebugUnitTest :app:assembleDebug :app:lintDebug` and fix all errors.
4. Update `CHANGELOG.md` / `README.md` if adding user-visible features or changing dependencies.
5. Open a pull request using [the PR template](.github/pull_request_template.md).
