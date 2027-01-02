-keep class com.pocketnode.agent.rust.NativeAgentBridge {
    *;
}
-keepclassmembers class com.pocketnode.agent.rust.NativeAgentBridge {
    public static boolean extractMovieThumb(java.lang.String, java.lang.String);
}
-dontwarn kotlin.**
