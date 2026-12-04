# Android build tools for the TT Diagnostics app: JDK 17, build-tools and one
# platform. No Gradle: the app uses only the framework's own classes.
# Building this image accepts the Android SDK License Agreement.
FROM eclipse-temurin:17-jdk
RUN apt-get update -qq && apt-get install -y -qq unzip zip curl >/dev/null
ENV SDK=/opt/sdk
RUN mkdir -p $SDK/cmdline-tools && cd /tmp \
 && curl -fsSL -o tools.zip https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip \
 && unzip -q tools.zip && mv cmdline-tools $SDK/cmdline-tools/latest && rm tools.zip \
 && (yes | $SDK/cmdline-tools/latest/bin/sdkmanager --licenses >/dev/null) \
 && $SDK/cmdline-tools/latest/bin/sdkmanager "platforms;android-35" "build-tools;35.0.0" >/dev/null
