# Versions Android

## 1.1.5 — version de développement

- Documentation Android, avertissement et attribution à Claude Code dans « À propos », mentions de confidentialité et licences des composants incluses.
- IA optionnelle : prévisualisation et confirmation des données envoyées. Les clés des anciennes versions doivent être réenregistrées pour être liées au fournisseur choisi. Une clé n’est pas réutilisée lors d’un changement de fournisseur.
- Le fonctionnement de la connexion est inchangé par rapport à la 1.1.4. Le renouvellement automatique dépend de l’accès d’appareil émis par ÉcoleDirecte et n’est pas garanti. Les essais automatisés utilisent des données fictives.
- Distribuer **uniquement l’APK Android de release signé** comme pièce jointe. Ne pas joindre de keystore, build de test, bundle AAB, journaux, archives manuelles ni fichiers de serveur. GitHub peut afficher ses archives automatiques de code source ; elles ne sont pas l’installateur.

## Vérification d’une release

1. Depuis le commit exact de publication, exécuter `./gradlew --no-daemon :app:testDebugUnitTest :app:assembleRelease`. Vérifier version, identifiant d’application, licence et absence de données ou de destinations internes dans l’APK.
2. L’APK release est non signé sans configuration locale. Signer hors du dépôt avec la clé de publication prévue. Comparer le certificat à la version précédente pour permettre une mise à jour sans désinstallation.
3. Vérifier la signature et le SHA-256. Ne joindre que l’APK signé. Reporter le SHA-256 dans les notes de version, pas dans une autre pièce jointe.
