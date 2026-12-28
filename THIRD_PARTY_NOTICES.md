# Composants tiers

Consultez l’[inventaire résolu des dépendances Android](ANDROID_DEPENDENCIES.md) pour les versions effectives. Les textes ci-dessous sont fournis sous `assets/licenses/` dans l’APK et consultables dans **Réglages → À propos → Licences tierces**.

- **AndroidX** (notamment Compose, Room, WorkManager, Glance), **Kotlin**, **kotlinx.coroutines**, **kotlinx.serialization** et les annotations **JetBrains** : [Apache License 2.0](app/src/main/assets/licenses/Apache-2.0.txt). Le wrapper **Gradle** est également distribué sous Apache 2.0 ; son JAR contient le texte de la licence.
- **Guava ListenableFuture** (Google), **Okio** (Square) et **JSpecify** : Apache License 2.0, d’après les descripteurs Maven des versions résolues. Le texte de la licence est fourni ci-dessus.
- **SQLCipher for Android 4.9.0**, `net.zetetic:sqlcipher-android` : copyright Zetetic LLC et [licence et avis SQLCipher](app/src/main/assets/licenses/SQLCipher.txt), tirés du tag amont `v4.9.0`. L’application utilise le paquet communautaire distribué sur Maven Central, pas une édition commerciale.
- **OpenSSL 3.0.16**, embarqué par SQLCipher dans les bibliothèques natives de cette version : [licence OpenSSL](app/src/main/assets/licenses/OpenSSL.txt) (Apache 2.0), tirée du tag amont `openssl-3.0.16`. Certaines parties ont des attributions supplémentaires dans le texte amont et le code du projet OpenSSL.
- Les bibliothèques de tests ne sont pas incluses dans l’APK de release. Leurs conditions s’appliquent séparément.

Ces textes ne constituent pas une licence générale sur le code de BetaSapiens. Voir [Mentions de distribution](LEGAL.md).
