# BetaSapiens Android

Application Android **tierce, indépendante et non officielle** pour consulter les notes, les devoirs et l’emploi du temps de son propre compte ÉcoleDirecte. **En développement**, elle est proposée à titre expérimental, sans garantie de disponibilité ni d’exactitude. Utilisation à vos risques et périls, dans les limites prévues par la loi. Pour une information scolaire importante, vérifiez toujours dans ÉcoleDirecte.

BetaSapiens est un projet de Nathan White, développé avec **Claude (Anthropic), via Claude Code**. BetaSapiens n’est ni éditée, ni approuvée, ni maintenue par ÉcoleDirecte, Aplim ou un établissement scolaire. Anthropic n’est pas l’éditeur de l’application.

## Télécharger et installer

- Android **8.0 ou plus**. Télécharger uniquement l’APK signé joint à la version souhaitée dans [GitHub Releases](../../releases). Aucun APK de test, bundle AAB ou serveur n’est distribué comme fichier de release.
- Installer l’APK téléchargé. Pour mettre à jour une version signée par la même clé, installer par-dessus **sans désinstaller**. En cas de signature incompatible, ne désinstallez pas sans avoir sauvegardé ce que vous souhaitez conserver.
- Connectez-vous uniquement avec un compte que vous êtes autorisé à utiliser. BetaSapiens ne crée pas de compte séparé. « Rester connecté » dépend d’un accès d’appareil émis par ÉcoleDirecte ; une reconnexion peut rester nécessaire.

## Fonctionnalités

- Notes, moyennes et simulations locales, devoirs et suivi personnel, agenda scolaire jour/semaine, rappels et widgets.
- Connexion Android directe en HTTPS à `api.ecoledirecte.com`, sans relais BetaSapiens. Ce dépôt ne contient que l’application Android ; il ne publie aucun site, passerelle, infrastructure ni donnée d’élève.
- Base scolaire locale chiffrée ; les widgets et rappels utilisent aussi des copies locales distinctes. L’IA externe est facultative et désactivée par défaut. Le texte de la demande et son destinataire s’affichent avant confirmation. Voir [Confidentialité](PRIVACY.md) avant de l’utiliser.

## Compiler ou contribuer

Prérequis : JDK 17 ou 21, SDK Android 35 et outils de plateforme Android. Le wrapper utilise Gradle 8.9.

```sh
export ANDROID_HOME=/chemin/vers/Android/Sdk
./gradlew --no-daemon :app:testDebugUnitTest :app:assembleDebug
```

Sous Windows, utiliser `gradlew.bat`. L’APK de développement est dans `app/build/outputs/apk/debug/` et utilise une clé de développement locale. Il n’est pas une mise à jour de l’APK distribué. Les tests de session utilisent des réponses synthétiques ; ils ne prouvent pas le renouvellement sur un compte réel. La clé de publication ne fait pas partie du dépôt.

Structure : `app/src/main` contient le code et les ressources Android, `app/src/test` les tests JVM, `app/src/debug` le banc d’essai visuel à données synthétiques exclu de la release, `app/schemas` les schémas de la base locale.

## Marques, droits et signalements

Les noms ÉcoleDirecte et Aplim ne servent qu’à identifier le service compatible. Consultez [les mentions de distribution](LEGAL.md) et [les licences tierces](THIRD_PARTY_NOTICES.md). Pour signaler un problème, ne joignez jamais d’identifiant, mot de passe, jeton, réponse de vérification, capture ou donnée scolaire à un ticket public. Voir [Signalement de sécurité](SECURITY.md).
