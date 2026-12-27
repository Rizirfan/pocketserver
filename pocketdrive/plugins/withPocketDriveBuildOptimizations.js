const fs = require('fs');
const path = require('path');
const {
  withAndroidManifest,
  withAppBuildGradle,
  withDangerousMod,
  withGradleProperties,
} = require('expo/config-plugins');

function setGradleProperty(props, key, value) {
  const existing = props.find((item) => item.type === 'property' && item.key === key);
  if (existing) {
    existing.value = value;
  } else {
    props.push({ type: 'property', key, value });
  }
}

module.exports = function withPocketDriveBuildOptimizations(config) {
  config = withGradleProperties(config, (cfg) => {
    const props = cfg.modResults;
    setGradleProperty(props, 'reactNativeArchitectures', 'arm64-v8a');
    setGradleProperty(props, 'android.enableMinifyInReleaseBuilds', 'true');
    setGradleProperty(props, 'android.enableShrinkResourcesInReleaseBuilds', 'true');
    setGradleProperty(props, 'android.enablePngCrunchInReleaseBuilds', 'true');
    setGradleProperty(props, 'expo.useLegacyPackaging', 'true');
    setGradleProperty(props, 'expo.gif.enabled', 'false');
    setGradleProperty(props, 'expo.webp.enabled', 'false');
    setGradleProperty(props, 'expo.webp.animated', 'false');
    setGradleProperty(props, 'EX_DEV_CLIENT_NETWORK_INSPECTOR', 'false');
    return cfg;
  });

  config = withAppBuildGradle(config, (cfg) => {
    let contents = cfg.modResults.contents;
    if (!contents.includes("resourceConfigurations += ['en']")) {
      contents = contents.replace(
        'versionName "1.0.0"',
        'versionName "1.0.0"\n        resourceConfigurations += [\'en\']'
      );
      cfg.modResults.contents = contents;
    }
    return cfg;
  });

  config = withAndroidManifest(config, (cfg) => {
    const app = cfg.modResults.manifest.application?.[0];
    if (app && app.$) {
      app.$['android:usesCleartextTraffic'] = 'true';
    }
    return cfg;
  });

  config = withDangerousMod(config, [
    'android',
    async (cfg) => {
      const proguardPath = path.join(
        cfg.modRequest.platformProjectRoot,
        'app',
        'proguard-rules.pro'
      );
      if (fs.existsSync(proguardPath)) {
        const marker = '# PocketDrive Native JNI Keep Rules';
        const current = fs.readFileSync(proguardPath, 'utf8');
        if (!current.includes(marker)) {
          const rules = `\n${marker}\n-keep class com.pocketdrive.nativebridge.** { *; }\n-keepclassmembers class com.pocketdrive.nativebridge.** { *; }\n`;
          fs.writeFileSync(proguardPath, current + rules, 'utf8');
        }
      }

      const workletsCmakePath = path.join(
        cfg.modRequest.projectRoot,
        'node_modules',
        'expo-modules-core',
        'android',
        'cmake',
        'worklets.cmake'
      );
      if (fs.existsSync(workletsCmakePath)) {
        const cmake = fs.readFileSync(workletsCmakePath, 'utf8');
        if (!cmake.includes('WORKLETS_STABLE_API_TARGET')) {
          const updated = cmake.replace(
            'use_expo_common(expo-modules-worklets)',
            'use_expo_common(expo-modules-worklets)\ntarget_compile_definitions(expo-modules-worklets PRIVATE WORKLETS_STABLE_API_TARGET="0.14.0")'
          );
          fs.writeFileSync(workletsCmakePath, updated, 'utf8');
        }
      }
      return cfg;
    },
  ]);

  return config;
};
