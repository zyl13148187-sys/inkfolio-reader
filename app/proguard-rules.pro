# Keep archive & charset libraries safe if minify is enabled later
-keep class org.apache.commons.compress.** { *; }
-keep class com.github.junrar.** { *; }
-keep class org.mozilla.universalchardet.** { *; }
-dontwarn java.awt.**
-dontwarn javax.imageio.**
