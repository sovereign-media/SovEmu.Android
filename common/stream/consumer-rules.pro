# WebRTC is called from native code (JNI) by name.
-keep class org.webrtc.** { *; }
-dontwarn org.webrtc.**
# The app's VP9 decoder's native methods are found by class and method name.
-keep class media.sovereign.sovemu.FullColourVp9Decoder { native <methods>; }
