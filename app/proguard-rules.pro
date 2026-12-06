# ---------------------------------------------------------------------------
# libGDX
# ---------------------------------------------------------------------------
# The Android backend hosts the GL surface and reflects into a few internal
# helper classes; keep it whole.
-keep class com.badlogic.gdx.backends.android.** { *; }
-keep class com.badlogic.gdx.backends.android.AndroidApplication* { *; }

# libGDX resolves platform services (FileHandleResolver, lifecycle wrappers)
# reflectively on some devices.
-keep class com.badlogic.gdx.InputAdapter { *; }
-keep class com.badlogic.gdx.scenes.scene2d.** { *; }

# Native methods of libgdx.so must not be renamed. Note the bare <methods>
# wildcard: "native <methods>()" is not valid R8 grammar.
-keepclasseswithmembernames class * {
    native <methods>;
}

# ---------------------------------------------------------------------------
# Game
# ---------------------------------------------------------------------------
# The application class is instantiated by the Android runtime.
-keep class com.vostrikov.sansvsplants.SansGameActivity { *; }

# Simulation entities are mutated by index in hot loops; keep them simple and
# un-obfuscated names make crash reports readable.
-keepclassmembers class com.vostrikov.sansvsplants.core.** {
    public *;
}

# ---------------------------------------------------------------------------
# Classes that the Android backend may look up but that this game never uses.
# R8 has no -optimizations switches, so nothing else is tuned here: the default
# proguard-android-optimize.txt already runs the full set of safe passes.
# ---------------------------------------------------------------------------
-dontwarn com.badlogic.gdx.backends.android.AndroidFragmentApplication
-dontwarn com.badlogic.gdx.utils.GdxBuild
-dontwarn com.badlogic.gdx.physics.box2d.utils.Box2DBuild
-dontwarn com.badlogic.gdx.jnigen.BuildTarget*
