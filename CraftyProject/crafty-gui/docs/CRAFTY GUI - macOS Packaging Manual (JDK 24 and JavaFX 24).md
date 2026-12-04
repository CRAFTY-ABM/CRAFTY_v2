# CRAFTY GUI – macOS DMG/PKG Packaging Manual (JDK 24 and JavaFX 24)

This guide creates a self-contained CRAFTY GUI installer for macOS. The installed application includes a custom Java 24 runtime and JavaFX 24, so end users do **not** need Java, Maven, Eclipse, or JavaFX.

> Important: macOS packages must be built on macOS. `jpackage` cannot create a `.dmg` or `.pkg` from Windows or Linux. Build once on Apple Silicon for `arm64/aarch64` users and once on an Intel Mac for `x86_64/x64` users.

---

## 0. Output and architecture

The included script creates one of these files:

```text
crafty-gui/target/installer/macos/aarch64/CraftyGUI-1.0.0.dmg
crafty-gui/target/installer/macos/x64/CraftyGUI-1.0.0.dmg
```

The architecture of the bundled runtime matches the Mac used to build it:

```bash
uname -m
# arm64   -> Apple Silicon
# x86_64  -> Intel
```

Do not mix architectures. The JDK, JavaFX JMODs, and build Mac must all have the same architecture.

---

## 1. Prerequisites

Install the following on the Mac used for packaging:

- JDK 24, matching the Mac architecture.
- Maven 3.9 or newer.
- JavaFX 24.0.1 JMODs for macOS, matching the Mac architecture.
- Xcode Command Line Tools when using a custom DMG icon or signing/notarizing.

Verify the tools:

```bash
java --version
javac --version
jlink --version
jpackage --version
mvn --version
```

All Java commands and the Java line reported by Maven should use JDK 24. If necessary, select it for the current terminal:

```bash
export JAVA_HOME=$(/usr/libexec/java_home -v 24)
export PATH="$JAVA_HOME/bin:$PATH"
```

Install Xcode Command Line Tools when required:

```bash
xcode-select --install
```

Unpack the matching JavaFX JMOD archive, for example:

```text
~/JavafxSDK/javafx-jmods-24.0.1/
├── javafx.base.jmod
├── javafx.controls.jmod
├── javafx.fxml.jmod
├── javafx.graphics.jmod
├── javafx.media.jmod
├── javafx.swing.jmod
└── javafx.web.jmod
```

Set its location if it differs from the default:

```bash
export JAVAFX_JMODS="$HOME/JavafxSDK/javafx-jmods-24.0.1"
```

---

## 2. macOS application icon

The repository contains this 1024 x 1024 PNG, derived from the Windows `logoICO.ico` asset:

```text
crafty-gui/src/installer/macos/CraftyGUI-icon.png
```

The packaging script automatically converts it to Apple's `.icns` format with `sips` and `iconutil`. This works both on a Mac and in the included GitHub Actions workflow, so no manual icon conversion is required.

To override it with a ready-made `.icns` file, put that file here:

```text
crafty-gui/src/installer/macos/CraftyGUI.icns
```

An `.icns` file can also be supplied from another location:

```bash
export ICON_FILE="/absolute/path/to/CraftyGUI.icns"
```

To use a different square PNG source instead:

```bash
export ICON_SOURCE="/absolute/path/to/1024x1024-icon.png"
```

---

## 3. Build the DMG with the provided script

From the CRAFTY project root:

```bash
chmod +x crafty-gui/scripts/package-macos.sh
./crafty-gui/scripts/package-macos.sh
```

The script performs these operations:

1. Confirms that it is running on macOS with JDK 24.
2. Confirms that matching JavaFX JMODs are available.
3. Builds `crafty-core` and `crafty-gui` with Maven.
4. Skips the Windows-only Maven Ant task that copies JavaFX DLLs.
5. Stages only the shaded CRAFTY GUI JAR.
6. Uses `jlink` through jpackage to embed Java and JavaFX.
7. Generates the `.icns` application icon from the included PNG when needed.
8. Creates and verifies the `.dmg` and prints its SHA-256 checksum.

`maven.antrun.skip=true` is essential because the current GUI POM contains Windows-specific JavaFX SDK paths.

---

## 4. Equivalent manual commands

These are the commands used by the script. Run them from the project root:

```bash
export JAVA_HOME=$(/usr/libexec/java_home -v 24)
export PATH="$JAVA_HOME/bin:$PATH"
export JAVAFX_JMODS="$HOME/JavafxSDK/javafx-jmods-24.0.1"

mvn -pl crafty-gui -am -Dmaven.antrun.skip=true clean package

rm -rf crafty-gui/target/macos-package-input
mkdir -p crafty-gui/target/macos-package-input
cp crafty-gui/target/crafty-gui-0.0.1-SNAPSHOT.jar \
   crafty-gui/target/macos-package-input/

jpackage \
  --type dmg \
  --input crafty-gui/target/macos-package-input \
  --dest crafty-gui/target/installer/macos \
  --temp crafty-gui/target/jpackage-temp-macos \
  --name CraftyGUI \
  --app-version 1.0.0 \
  --vendor CESR \
  --description "CRAFTY graphical user interface" \
  --main-jar crafty-gui-0.0.1-SNAPSHOT.jar \
  --main-class de.cesr.crafty.gui.main.FxMain \
  --module-path "$JAVAFX_JMODS" \
  --add-modules javafx.controls,javafx.fxml,javafx.swing,javafx.web,java.logging,java.management \
  --java-options "--enable-native-access=ALL-UNNAMED" \
  --java-options "--add-opens=java.base/java.lang=ALL-UNNAMED" \
  --mac-package-identifier de.cesr.crafty.gui \
  --mac-package-name CraftyGUI \
  --verbose
```

Add this line before `--verbose` when an icon is available:

```bash
  --icon crafty-gui/src/installer/macos/CraftyGUI.icns \
```

Why use JMODs instead of the JavaFX SDK JARs? The JMODs allow `jlink` to put both JavaFX classes and the matching native macOS libraries into the custom runtime.

---

## 4A. Build without owning a Mac: GitHub Actions

The repository includes:

```text
.github/workflows/build-macos.yml
```

This workflow uses GitHub-hosted macOS runners to build both architectures:

- `macos-15` creates the Apple Silicon `aarch64` package.
- `macos-15-intel` creates the Intel `x64` package.

To run it:

1. Push the complete CRAFTY project to a GitHub repository.
2. Open the repository on GitHub.
3. Select **Actions**.
4. Select **Build macOS installers**.
5. Select **Run workflow**.
6. Keep `dmg` selected and enter the desired version.
7. Wait for both architecture jobs to finish.
8. Download both artifacts from the workflow run page.

The artifacts contain the package and its `.sha256` checksum:

```text
CraftyGUI-macOS-aarch64-1.0.0-dmg
CraftyGUI-macOS-x64-1.0.0-dmg
```

No Apple certificate is needed for the initial unsigned test build. Gatekeeper will warn about an unsigned application; signing and notarization are covered below for a public release.

---

## 5. Create a PKG instead of a DMG

The default script output is a drag-and-drop `.dmg`. To create a macOS Installer package:

```bash
PACKAGE_TYPE=pkg ./crafty-gui/scripts/package-macos.sh
```

The result is `CraftyGUI-1.0.0.pkg`. A `.pkg` uses the macOS Installer application, while a `.dmg` normally lets the user drag `CraftyGUI.app` into Applications.

---

## 6. Test an unsigned package locally

Verify the disk image:

```bash
hdiutil verify crafty-gui/target/installer/macos/*/CraftyGUI-1.0.0.dmg
```

Open the DMG, drag `CraftyGUI.app` into Applications, and start it. Confirm that it runs even when no separate Java is selected in the terminal.

An unsigned application will normally be blocked or warned about by Gatekeeper. For a local test, Control-click the application, select **Open**, then confirm **Open**. Public distribution should use signing and notarization instead.

Inspect the bundled runtime:

```bash
ls -l /Applications/CraftyGUI.app/Contents/runtime/Contents/Home/lib/server/libjvm.dylib
```

---

## 7. Sign the application/package for distribution

For public distribution outside the Mac App Store, enroll in the Apple Developer Program and install the appropriate Developer ID certificates in the login keychain.

List available identities:

```bash
security find-identity -v -p codesigning
```

Build a signed DMG:

```bash
export MAC_SIGN=true
export MAC_SIGNING_KEY_USER_NAME="Your Company or Team Name"
./crafty-gui/scripts/package-macos.sh
```

If the identity is stored in a non-default keychain:

```bash
export MAC_SIGNING_KEYCHAIN="/absolute/path/to/signing.keychain-db"
```

Check the signed application after mounting the DMG:

```bash
codesign --verify --deep --strict --verbose=2 \
  "/Volumes/CraftyGUI/CraftyGUI.app"
```

---

## 8. Notarize and staple the DMG

Store notarization credentials once:

```bash
xcrun notarytool store-credentials "CRAFTY_NOTARY" \
  --apple-id "developer@example.org" \
  --team-id "YOUR_TEAM_ID" \
  --password "APP_SPECIFIC_PASSWORD"
```

Submit the signed DMG and wait for Apple:

```bash
case "$(uname -m)" in
  arm64) ARCH_LABEL="aarch64" ;;
  x86_64) ARCH_LABEL="x64" ;;
esac
DMG="crafty-gui/target/installer/macos/$ARCH_LABEL/CraftyGUI-1.0.0.dmg"
xcrun notarytool submit "$DMG" --keychain-profile "CRAFTY_NOTARY" --wait
xcrun stapler staple "$DMG"
xcrun stapler validate "$DMG"
```

Final Gatekeeper check:

```bash
spctl --assess --type open --context context:primary-signature --verbose=2 "$DMG"
```

---

## 9. Troubleshooting

| Symptom | Likely cause and fix |
|---|---|
| `macOS packages must be built on macOS` | Run the script on a Mac; cross-platform jpackage builds are unsupported. |
| `JavaFX JMODs were not found` | Set `JAVAFX_JMODS` to the extracted macOS JavaFX 24.0.1 JMOD directory. |
| `Bad CPU type in executable` | JDK/JavaFX/package architecture does not match the Mac. Build separate Apple Silicon and Intel packages. |
| Maven Ant task refers to `C:/Users/...` | Use the supplied script or pass `-Dmaven.antrun.skip=true`. |
| GUI works in the IDE but packaged app fails | Check that the JMOD architecture and JDK architecture match, then rebuild from a clean target. |
| Installer uses the Java coffee-cup icon | Confirm that `crafty-gui/src/installer/macos/CraftyGUI-icon.png` exists, then rebuild the DMG. |
| Gatekeeper says the developer cannot be verified | The package is unsigned or not notarized. Sign, notarize, and staple it for public distribution. |
| `No suitable pipeline found` | Incorrect or missing JavaFX native libraries, usually caused by using JARs/SDK files instead of matching macOS JMODs. |
| jpackage reports an existing output/temp directory | Remove only `crafty-gui/target/jpackage-temp-macos-*` and the corresponding installer output, then retry. |

---

## 10. Release checklist

- Build on both Apple Silicon and Intel if both audiences are supported.
- Use JDK 24 and JavaFX JMODs 24.0.1 of the same architecture.
- Run the CRAFTY tests during the Maven package phase.
- Verify the DMG with `hdiutil verify`.
- Install and launch the application on a clean Mac account.
- Confirm the bundled runtime exists inside `CraftyGUI.app`.
- Sign, notarize, and staple public releases.
- Publish the SHA-256 checksum printed by the script.

Official references:

- [Oracle JDK 24 jpackage User's Guide](https://docs.oracle.com/en/java/javase/24/jpackage/)
- [Oracle JDK 24 basic packaging](https://docs.oracle.com/en/java/javase/24/jpackage/basic-packaging.html)
- [Oracle JDK 24 packaging prerequisites](https://docs.oracle.com/en/java/javase/24/jpackage/packaging-overview.html)
- [Oracle JDK 24 jpackage resource overrides](https://docs.oracle.com/en/java/javase/24/jpackage/override-jpackage-resources.html)
