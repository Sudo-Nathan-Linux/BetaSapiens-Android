# Confidentialité de BetaSapiens Android

## Ce qui quitte le téléphone

- **ÉcoleDirecte** reçoit directement et en HTTPS les éléments nécessaires à la connexion, la réponse de vérification si demandée et les requêtes de synchronisation. Le mode « Rester connecté » demande un accès d’appareil que le service peut refuser ou ne pas émettre. Aucun serveur BetaSapiens ne relaie ces échanges. Les traitements effectués par ÉcoleDirecte sont distincts ; renseignez-vous auprès de votre établissement ou d’[Aplim](https://www.aplim.fr/politique-de-confidentialite/).
- **IA externe, facultative** : désactivée par défaut. Après activation, configuration d’une clé et confirmation, le téléphone contacte le fournisseur indiqué à l’écran (OpenRouter, OpenAI, Anthropic ou Google Gemini). OpenRouter relaie la demande au fournisseur du modèle. La demande peut contenir des statistiques de notes, des matières et des mots-clés tirés des catégories d’évaluation, ou des horaires et titres de cours ou devoirs. L’écran de confirmation montre le texte avant l’envoi. Ces données ne sont pas nécessairement anonymes. N’envoyez rien si vous ne souhaitez pas ce transfert ou si vous n’y êtes pas autorisé. Les graphiques locaux fonctionnent sans IA.
- **Exports** : tout fichier, lien ou diagnostic que vous partagez est transmis par l’outil de partage choisi. Relisez le contenu et retirez les informations personnelles avant de le transmettre. N’envoyez jamais de rapport ni de capture contenant des données d’élève dans un ticket public.

## Ce qui est conservé sur le téléphone

La base scolaire locale utilise Room et SQLCipher ; les renseignements de session sont chiffrés avec une clé protégée par Android Keystore. Pour les widgets et les rappels, des extraits (par exemple matière, salle, note ou titre de devoir) sont aussi stockés hors de cette base dans les préférences privées de l’application ou les données de travail WorkManager, sans chiffrement applicatif supplémentaire. Les widgets et notifications peuvent les rendre visibles sur l’appareil. Vérifiez vos réglages d’écran verrouillé. La sauvegarde des identifiants pour préremplir le formulaire est une option séparée, désactivée par défaut. La clé IA est chiffrée, associée au fournisseur choisi et ne migre pas vers un autre fournisseur. Après mise à jour, les anciennes clés non associées ne sont pas réutilisées. Les sauvegardes Android de l’application sont désactivées.

Le journal détaillé, facultatif et local, est désactivé par défaut. Il conserve des catégories d’événements techniques (ex. état de la connexion, codes et délais), pas les mots de passe, cookies, jetons, réponses de vérification ni les corps de réponses. Vous pouvez l’exporter ou l’effacer dans **Réglages → Diagnostic**.

## Effacer les données

Dans les réglages du compte, **Oublier les identifiants enregistrés** efface ceux mémorisés pour le formulaire. **Se déconnecter** efface session, accès d’appareil et identifiants enregistrés, et annule les rappels planifiés. Le cache scolaire et les données déjà affichées dans les widgets restent sur l’appareil. **Effacer les données et changer de compte** vide aussi la base scolaire et réinitialise les widgets. Pour effacer tout le stockage local, y compris les autres réglages, effacez le stockage de l’application dans les réglages Android. La clé IA peut être oubliée dans les réglages IA. Les fichiers exportés, notifications déjà affichées et données transmises à un fournisseur externe se gèrent séparément.

Le mainteneur ne vous demande jamais votre compte ÉcoleDirecte, votre code de vérification ou votre clé API pour une demande d’assistance.
