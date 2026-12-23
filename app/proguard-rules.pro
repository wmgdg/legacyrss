-dontobfuscate
-keepattributes Signature,InnerClasses,EnclosingMethod

# BouncyCastleProvider はアルゴリズムをクラス名の文字列で読み込む
-keep class legacy.bc.jce.provider.** { *; }
-keep class legacy.bc.jcajce.provider.asymmetric.X509* { *; }
-keep class legacy.bc.jcajce.provider.asymmetric.RSA* { *; }
-keep class legacy.bc.jcajce.provider.asymmetric.EC* { *; }
-keep class legacy.bc.jcajce.provider.asymmetric.x509.** { *; }
-keep class legacy.bc.jcajce.provider.asymmetric.rsa.** { *; }
-keep class legacy.bc.jcajce.provider.asymmetric.ec.** { *; }
-keep class legacy.bc.jcajce.provider.asymmetric.util.** { *; }
-keep class legacy.bc.jcajce.provider.digest.SHA* { *; }

# Android に無い javax.naming / 新しい javax.net.ssl への参照 (未使用)
-dontwarn legacy.bc.**

# エラー詳細に行番号を出す
-keepattributes SourceFile,LineNumberTable
