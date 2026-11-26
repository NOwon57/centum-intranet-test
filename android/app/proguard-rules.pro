# kotlinx.serialization: @Serializable 클래스의 serializer를 남긴다
-keepattributes *Annotation*, InnerClasses
-keepclassmembers class kr.centum.intranet.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-dontwarn org.slf4j.**
