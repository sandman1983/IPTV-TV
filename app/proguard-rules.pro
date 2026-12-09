# Règles R8 pour Elite TV.
# Les bibliothèques (Media3, Coil, OkHttp, Compose) apportent leurs propres règles automatiquement.

# Les rapports de plantage gardent les bons numéros de ligne.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Filet de sécurité : réglage du décodeur (matériel / logiciel) dans Media3.
-keepclassmembers class androidx.media3.exoplayer.DefaultRenderersFactory {
    *** mediaCodecSelector;
}

# Avertissements sans conséquence de classes optionnelles d'OkHttp.
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
