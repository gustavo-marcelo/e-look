# e-look - regras de ofuscação/otimização (R8) para o build de release.

# Pigeon: as classes de mensagens e a implementação do host são instanciadas
# pelo código gerado / chamadas de plataforma.
-keep class ai.espalha.elook.** { *; }

# Room: implementações geradas (_Impl) são carregadas por reflexão.
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-dontwarn androidx.room.paging.**

# OkHttp / Conscrypt opcionais (não usados, mas referenciados pela biblioteca).
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn kotlinx.coroutines.debug.**

# Preserva nomes de classes do Flutter embedding usadas via JNI.
-keep class io.flutter.** { *; }
-keep class io.flutter.plugins.** { *; }

# Deferred components do Flutter (Play Core) não são usados neste app.
-dontwarn com.google.android.play.core.**
