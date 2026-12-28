<p align="center">
  <img src="docs/banner.svg" width="900" alt="BetaSapiens — Le quotidien scolaire sur Android">
</p>

# BetaSapiens Android

**Le prochain cours, le devoir à rendre et les dernières notes, au même endroit.** BetaSapiens est une application Android indépendante et non officielle pour les élèves qui utilisent ÉcoleDirecte.

[**Télécharger l’APK signé**](https://github.com/Sudo-Nathan-Linux/BetaSapiens-Android-Modern-Unofficial-Ecole-Direct-App/releases/tag/v1.1.5) · [Voir l’application](#aperçu) · [Voir la feuille de route](#en-développement)

**Android 8.0+** · **Préversion 1.1.5** · **Jetpack Compose**

## Aperçu

<p align="center">
  <a href="docs/screenshots/planning.webp"><img src="docs/screenshots/planning.webp" width="245" alt="Emploi du temps : grille hebdomadaire, matières colorées et horaires"></a>
  <a href="docs/screenshots/devoirs.webp"><img src="docs/screenshots/devoirs.webp" width="245" alt="Devoirs : échéances, filtres et état d’avancement"></a>
  <a href="docs/screenshots/reglages-planning.webp"><img src="docs/screenshots/reglages-planning.webp" width="245" alt="Réglages du planning : vue par défaut, densité des créneaux et taille des cartes"></a>
</p>

*De gauche à droite : planning, devoirs et réglages du planning. Captures de l’application Android avec des données fictives.*

## Fonctionnalités

- **Emploi du temps** — passe de la vue jour à la vue semaine pour retrouver tes cours, tes salles et les changements d’horaires.
- **Devoirs** — retrouve une échéance par matière ou par recherche et organise ton avancement avec des statuts, notes personnelles et sous-tâches. Ce suivi reste dans BetaSapiens.
- **Notes et moyennes** — consulte tes résultats par matière, visualise leur évolution et simule l’effet d’une prochaine note sans modifier tes résultats officiels.
- **Organisation personnelle** — retrouve les tâches et les cours de la journée, et fixe-toi des objectifs de moyenne.
- **Widgets et rappels** — garde le prochain cours, les devoirs ou un résumé à portée de main. Les rappels sont configurables.
- **Apparence** — choisis le thème clair ou sombre, les couleurs et la densité du planning.
- **IA facultative** — demande une synthèse ou une suggestion de planning. L’option est désactivée par défaut ; le texte et son destinataire s’affichent avant l’envoi.

## En développement

- **Rester connecté plus longtemps** — le renouvellement automatique est en cours de fiabilisation. Si ÉcoleDirecte ne fournit pas d’accès d’appareil, il faut encore se reconnecter manuellement.
- **Mieux reprendre après une perte de réseau** — améliorer la reprise des synchronisations et rendre plus clair ce qui a été actualisé ou reste en cache.
- **Mode démo sans compte** — piste pour découvrir l’application avant de se connecter. Les données fictives visibles ci-dessus ne sont pour l’instant accessibles que dans la version de développement.

BetaSapiens ne gère pas la messagerie ni l’espace documentaire d’ÉcoleDirecte. Ce dépôt concerne uniquement **Android**.

## Installation

1. Ouvre la [préversion 1.1.5](https://github.com/Sudo-Nathan-Linux/BetaSapiens-Android-Modern-Unofficial-Ecole-Direct-App/releases/tag/v1.1.5) et télécharge `BetaSapiens-1.1.5.apk` dans **Assets**.
2. Ouvre l’APK sur Android. Si tu as déjà installé une version signée avec la même clé, installe la mise à jour par-dessus, sans désinstaller.
3. Connecte-toi avec ton compte ÉcoleDirecte autorisé. Aucun compte BetaSapiens séparé n’est nécessaire.

<details>
<summary><strong>Compiler et tester le projet</strong></summary>

Prérequis : JDK 17 ou 21, SDK Android 35 et outils de plateforme Android. Le wrapper utilise Gradle 8.9.

```sh
export ANDROID_HOME=/chemin/vers/Android/Sdk
./gradlew --no-daemon :app:testDebugUnitTest :app:assembleDebug
```

Sous Windows, utilise `gradlew.bat`. L’APK de développement est dans `app/build/outputs/apk/debug/` et ne peut pas remplacer l’APK de release s’il est signé avec une autre clé. Les tests de session utilisent des réponses fictives.

- `app/src/main` : écrans, ressources et intégrations Android.
- `app/src/test` : tests JVM.
- `app/src/debug` : aperçu de l’app sans compte, exclu de la release.

</details>

## À propos

Projet de **Nathan White**, réalisé avec **Claude Code (Anthropic)**. L’application se connecte directement à ÉcoleDirecte en HTTPS, sans relais BetaSapiens. Ce projet en développement n’est ni affilié à ÉcoleDirecte ou Aplim, ni approuvé par eux. Utilise-le à tes risques et périls, dans les limites prévues par la loi ; pour une information scolaire importante, vérifie dans ÉcoleDirecte.

[Confidentialité](PRIVACY.md) · [Mentions légales](LEGAL.md) · [Licences tierces](THIRD_PARTY_NOTICES.md) · [Signaler un problème de sécurité](SECURITY.md)
