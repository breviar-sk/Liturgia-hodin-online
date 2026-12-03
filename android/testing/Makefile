ROOT := $(abspath ../..)
CLASSES := $(ROOT)/android/build/settings-test
JAVA ?= java
JAVAC ?= javac
PYTHON ?= python3
NODE ?= node
APK_ANALYZER ?= apkanalyzer
RELEASE_APK ?= $(ROOT)/android/build/outputs/apk/release/android-release.apk
RELEASE_MAPPING ?= $(ROOT)/android/build/outputs/mapping/release/mapping.txt

.PHONY: settings
settings:
	$(MAKE) -C $(ROOT)/source
	mkdir -p $(CLASSES)
	$(JAVAC) -d $(CLASSES) ../src/sk/breviar/android/SettingsXml.java SettingsXmlTest.java
	$(JAVA) -cp $(CLASSES) sk.breviar.android.SettingsXmlTest $(ROOT)

.PHONY: taps
taps:
	$(PYTHON) check_tap_navigation.py

.PHONY: zoom
zoom:
	$(NODE) check_zoom.js

.PHONY: colors
colors:
	$(PYTHON) check_colors.py

.PHONY: release-check
release-check:
	$(PYTHON) check_release.py "$(RELEASE_APK)" "$(RELEASE_MAPPING)" --apkanalyzer "$(APK_ANALYZER)"
