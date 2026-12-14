# Add reviewed keep rules here when enabling minification.

# WebRTC uses JNI to access native classes and callbacks.
-keep class org.webrtc.** { *; }
-dontwarn org.webrtc.**

# Media3 playback uses runtime framework integration.
-keep class androidx.media3.** { *; }
