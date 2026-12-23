# Правила R8 для release-сборки.
# Рефлексия в DeviceManager идёт только по классам и константам Android Framework
# (PowerProfile, BatteryManager) — R8 их не переименовывает, отдельные keep-правила не нужны.
# Любая ошибка рефлексии перехватывается через runCatching, поля на экране просто будут пустыми.

# --- Filament / Sceneview (3D-станция): нативный код обращается к Java-классам по именам
-keep class com.google.android.filament.** { *; }
-keep class io.github.sceneview.** { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}
-dontwarn com.google.android.filament.**
-dontwarn io.github.sceneview.**

# --- MediaPipe: нативный код обращается к Java-классам по именам
-keep class com.google.mediapipe.** { *; }
-keep class com.google.protobuf.** { *; }
-dontwarn com.google.mediapipe.**
