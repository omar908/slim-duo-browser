# Keep Gson model classes for JS extraction and data layer
-keepclassmembers class * {
    @com.google.gson.annotations.SerializedName <fields>;
}

-keep class com.squirrelly.slimbrowser.data.** { *; }
-keep class com.squirrelly.slimbrowser.ui.ExtractionResult { *; }
-keep class com.squirrelly.slimbrowser.ui.RawLink { *; }
-keep class com.squirrelly.slimbrowser.ui.RawMeta { *; }
