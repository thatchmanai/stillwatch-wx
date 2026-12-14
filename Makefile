# Portal Weather — framework-only build, modeled on the provisioner kit's
# sentinel Makefile. minSdk/targetSdk 28 (Portal Gen 1, Android 9).
SDK ?= $(HOME)/Android/Sdk
BUILD_TOOLS ?= $(SDK)/build-tools/37.0.0
ANDROID_JAR ?= $(SDK)/platforms/android-36/android.jar
KEYSTORE ?= $(HOME)/.android/debug.keystore

BUILD := build
SRC := src/dev/portal/weather/MainActivity.java src/dev/portal/weather/RadarView.java
CLASSES := $(BUILD)/classes
CLASSES_JAR := $(BUILD)/weather-classes.jar
DEX := $(BUILD)/classes.dex
UNSIGNED := $(BUILD)/portal-weather-unsigned.apk
ALIGNED := $(BUILD)/portal-weather-aligned.apk
APK := $(BUILD)/portal-weather.apk

.PHONY: all clean
all: $(APK)

$(APK): $(UNSIGNED)
	$(BUILD_TOOLS)/zipalign -f 4 $(UNSIGNED) $(ALIGNED)
	$(BUILD_TOOLS)/apksigner sign --ks $(KEYSTORE) --ks-pass pass:android \
		--key-pass pass:android --out $(APK) $(ALIGNED)
	$(BUILD_TOOLS)/apksigner verify --verbose $(APK)

$(UNSIGNED): AndroidManifest.xml $(DEX) $(wildcard assets/*.jpg)
	mkdir -p $(BUILD)
	$(BUILD_TOOLS)/aapt package -f -M AndroidManifest.xml \
		-A assets -S res -I $(ANDROID_JAR) -F $(UNSIGNED)
	cd $(BUILD) && $(BUILD_TOOLS)/aapt add \
		portal-weather-unsigned.apk classes.dex

$(DEX): $(SRC)
	mkdir -p $(BUILD) $(CLASSES)
	javac -source 8 -target 8 -cp $(ANDROID_JAR) -d $(CLASSES) $(SRC)
	cd $(CLASSES) && jar cf ../weather-classes.jar .
	$(BUILD_TOOLS)/d8 --min-api 28 --output $(BUILD) $(CLASSES_JAR)

clean:
	rm -rf $(BUILD)
