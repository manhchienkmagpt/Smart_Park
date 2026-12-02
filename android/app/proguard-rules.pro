# Retrofit, OkHttp, kotlinx.serialization, Hilt và Room đều kèm consumer rules trong AAR.
# Giữ thông tin dòng lỗi cho crash report nhưng ẩn tên file gốc.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# DTO @Serializable: giữ serializer sinh tự động
-keepclassmembers @kotlinx.serialization.Serializable class vn.atbm.park.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}

# Xoá log debug trong bản release (không lộ dữ liệu qua logcat)
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
