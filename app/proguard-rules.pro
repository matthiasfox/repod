# Spotify App Remote SDK: its optional Jackson mapper and build-time annotations are not shipped
# (rePod uses the Gson mapper). The SDK's own consumer rules keep its protocol types.
-dontwarn com.fasterxml.jackson.**
-dontwarn com.spotify.base.annotations.**
# Gson reads the protocol types reflectively.
-keepattributes Signature, *Annotation*
# The SDK talks to the Spotify app through reflective JSON mapping; keep it whole rather than risk a
# stripped member that can only fail on a device with Spotify installed.
-keep class com.spotify.** { *; }
