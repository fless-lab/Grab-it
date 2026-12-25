# Grab'it — Nouveau moteur de téléchargement (chantier 1)

Date : 2026-11-08
Statut : validé par l'utilisateur le 2026-11-08

## 1. Pourquoi

Grab'it est un téléchargeur vidéo Android (Kotlin, Compose, Hilt, Room, youtubedl-android/yt-dlp, FFmpeg, Media3).
C'est le socle des chantiers suivants (lecteur avancé, navigateur, catalogue légal streamable + téléchargeable). Tout
ce qui viendra après dépend d'un moteur de téléchargement fiable.

Aujourd'hui, l'utilisateur constate, **de façon aléatoire, quel que soit le site** :

- des téléchargements qui « se perdent » ;
- des téléchargements marqués terminés qui lancent un streaming quand on les ouvre ;
- des téléchargements bloqués qui n'avancent plus jamais ;
- une reprise après pause qui ne marche quasiment jamais ;
- des téléchargements qui échouent si on quitte l'app.

Une session de logs sur l'appareil de test (Pixel 7 Pro, Android 17, Grab'it 1.2.3) montre que YouTube et d'autres
sites fonctionnent quand tout se passe bien. Le problème n'est donc pas un extracteur cassé mais la robustesse du moteur.

### Causes identifiées dans le code actuel

| Symptôme | Cause | Où |
|---|---|---|
| Se perd | Fichiers en cours dans `cacheDir` (purgeable par Android) | `GrabitDownloadManager.kt:53` |
| Se perd | Fichier temporaire nommé d'après le titre ; collisions ; le fichier final est « deviné » (le plus récent qui commence par le titre — peut être un `.srt`, un `.part`, ou celui d'un autre téléchargement) | `:87`, `:158` |
| Se perd | Échec de copie SAF avalé ; dernier recours = laisser le fichier dans le cache | `:281`, `:325` |
| Se perd | `allowBackup=true` restaure une base qui pointe vers des URIs sans permission | Manifest |
| Terminé mais streame | Le lecteur bascule silencieusement en streaming si la lecture locale échoue (souvent : VP9/AV1 non décodable) | `PlayerActivity.kt:214-236` |
| Terminé mais streame | Tout statut non COMPLETED (y compris FAILED, et la fenêtre fusion FFmpeg + copie où la carte affiche ~100 %) ouvre en streaming | `NavGraph.kt:117`, `:175` |
| Bloqué | Aucune réconciliation au démarrage : un téléchargement marqué DOWNLOADING quand le process meurt le reste pour toujours | — |
| Bloqué | `activeDownloads` (mutableSet) accédé par plusieurs coroutines `Dispatchers.IO` ; `processQueue` concurrent → même téléchargement lancé deux fois, deux yt-dlp sur le même fichier | `DownloadService.kt:39`, `:214` |
| Bloqué | Progression « vidéo 0-50 % / audio 50-100 % » réinitialisée à la reprise + `maxOf` → barre figée | `GrabitDownloadManager.kt:124-134` |
| Bloqué | Le service s'arrête alors qu'il reste des WAITING_NETWORK → plus de callback réseau → jamais repris | `DownloadService.kt:224` |
| Bloqué | `updateYoutubeDL` à chaque démarrage, possiblement pendant un téléchargement | `GrabitApp.kt:44` |
| Bloqué / lent | `runBlocking` + écriture Room à chaque ligne de progression yt-dlp | `GrabitDownloadManager.kt:139` |
| Reprise cassée | La pause tue le process **avant** d'écrire PAUSED → le `catch` voit une erreur → relance 5 s plus tard | `:239`, `:244`, `:173` |
| Reprise cassée | Reprise réseau via `resetForRetry` remet la progression à 0 | `DownloadDao.resetForRetry` |
| Quitter l'app | Service `dataSync` : limite de 6 h/24 h depuis targetSdk 35, `onTimeout` non géré ; `START_NOT_STICKY` | Manifest, `DownloadService` |
| Fichiers | Double dossier `Download/Grabit/Grabit/…` (on crée « Grabit » dans un dossier choisi qui s'appelle déjà Grabit) | `GrabitDownloadManager.kt:257` |

## 2. Objectifs

1. **Un téléchargement lancé ne se perd jamais.** Il finit, ou il est en pause, ou il attend (réseau, Wi-Fi, stockage),
   ou il a échoué avec une raison claire et une action possible. Jamais d'état fantôme.
2. **Il survit à tout** : app quittée, app tuée, téléphone redémarré, réseau coupé, changement Wi-Fi/données.
3. **Pause / reprise fiables**, sans perte des octets déjà téléchargés.
4. **« Terminé » veut dire : un fichier local vérifié et lisible sur cet appareil.** Ouvrir un téléchargement terminé lit
   toujours le fichier local. Le streaming n'est jamais un repli silencieux.
5. **Progression honnête et fluide** : pourcentage global réel (vidéo + audio), vitesse, temps restant, et une étape
   visible « Finalisation » pour la fusion et la copie.
6. **Erreurs compréhensibles** et actionnables, avec réessai automatique intelligent selon le type d'erreur.
7. **Moteur yt-dlp toujours à jour sans casser les téléchargements en cours.**
8. **Toute l'app en français et en anglais** (pas seulement le moteur).
9. Fluidité : l'UI ne doit pas ramer pendant les téléchargements.

## 3. Non-objectifs (chantiers suivants)

- Le lecteur avancé (gestes, épisodes, sous-titres en ligne…) — chantier 2. Ici on ne touche au lecteur que pour le
  contrat « terminé = local » (§4.11).
- Le navigateur et le bloqueur de pub — chantier 3. Ici on prévoit seulement l'entrée « cookies » du moteur (§4.10).
- Le catalogue et le backend — chantier 4.

## 4. Anti-objectifs (échec même si « ça marche »)

- Un fichier téléchargé qui disparaît, ou des octets jetés alors qu'on aurait pu les garder.
- Un repli silencieux sur le streaming.
- Une erreur avalée sans trace (`catch (_: Exception) {}`).
- Une UI qui saccade pendant un téléchargement.
- Un téléchargement qui reste « en cours » sans rien faire.

## 5. Contraintes

- Stack existante conservée : Kotlin, Jetpack Compose, Hilt, Room, DataStore, youtubedl-android (junkfood02) + FFmpeg,
  Media3. minSdk 26, targetSdk 35.
- Appareil de test principal : Pixel 7 Pro, Android 17 (connecté en adb sur la machine de dev).
- Distribution hors Play Store (APK, Aptoide, Uptodown) : l'app doit **fonctionner sans** Google Play Services.
  *Choix de l'auteur de la spec :* Firebase Analytics + Crashlytics (déjà présents) sont **conservés** — c'est l'option
  retenue dans la roadmap (étape 20). Les erreurs du moteur sont aussi envoyées à Crashlytics en « non-fatal » (sans
  URL ni données personnelles), en plus des logs par téléchargement.
- Taille de l'APK : *choix de l'auteur de la spec :* si la solution YouTube impose un moteur JavaScript natif, on
  passe à des **APK par architecture** (arm64-v8a, armeabi-v7a, x86_64) + un APK universel. La CI publie les quatre ;
  la mise à jour intégrée télécharge celui qui correspond à l'appareil. Pas de plafond de taille strict, mais
  l'APK arm64 doit rester raisonnable (objectif : sous 120 Mo).
- Migration Room : l'historique existant des utilisateurs doit être conservé. Base actuelle : version 5,
  `exportSchema = false`, `fallbackToDestructiveMigration()` (`AppModule.kt:22`). Le schéma v5 de départ est celui de
  `DownloadEntity` au tag `v1.2.3` (la version installée chez les utilisateurs). Écrire une vraie migration 5→6, activer
  `exportSchema` et retirer le fallback destructif.
- Aucun contenu piraté, aucune intégration de sources pirates (vaut pour tous les chantiers).

## 6. Conception

### 6.1 Exécution en arrière-plan

- **API 34+ : jobs « user-initiated data transfer »** (JobScheduler, `setUserInitiated(true)`, permission
  `RUN_USER_INITIATED_JOBS`, notification attachée via `setNotification`). C'est le mécanisme qu'Android recommande
  pour les téléchargements lancés par l'utilisateur : pas de limite de 6 h, contraintes réseau natives, reprise après
  kill. Gérer `onStopJob` (arrêt par le système) comme une pause automatique avec reprise.
- **API 26-33 : service de premier plan `dataSync`** (comme aujourd'hui), mais `START_STICKY` + réconciliation (§6.4).
  *Choix de l'auteur de la spec :* sur ce chemin, le service **reste actif** tant qu'un téléchargement est actif **ou en
  attente** (réseau, Wi-Fi, stockage), avec une notification « En attente du réseau… ». Il écoute lui-même le réseau.
  On n'essaie pas de le relancer depuis un job en arrière-plan (interdit depuis Android 12).
- **Cas où Android exige une action de l'utilisateur** (app arrêtée de force, relance d'un job user-initiated refusée
  depuis l'arrière-plan) : les téléchargements passent en `PAUSED` avec une notification « Touchez pour reprendre ».
  Au prochain lancement de l'app, la réconciliation (§6.4) les remet en file automatiquement.
- Une seule abstraction côté app (`DownloadScheduler` ou équivalent) masque la différence.
- Le service/job ne s'arrête jamais tant qu'il reste du travail actif ; les attentes (réseau, Wi-Fi) sont confiées aux
  contraintes du système, pas à un callback qui meurt avec le service.

### 6.2 Un seul propriétaire de la file

- Un `DownloadEngine` singleton est le **seul** à lancer, mettre en pause, annuler ou reprendre un téléchargement.
- Toutes les transitions d'état passent par lui, sérialisées (Mutex ou acteur/Channel). Plus d'ensemble mutable partagé
  entre coroutines.
- **La base Room est la source de vérité** de l'état ; l'état en mémoire n'est qu'un cache pour la progression rapide.
- Limite de téléchargements simultanés : réglage 1 à 5, défaut 3.

### 6.3 Machine à états

```
QUEUED → EXTRACTING → DOWNLOADING → POST_PROCESSING → FINALIZING → COMPLETED
   ↑          │             │               │               │
   │          └──────┬──────┴───────┬───────┴───────────────┘
   │                 ▼              ▼
   ├──────────── PAUSED      WAITING (raison : NETWORK | WIFI | STORAGE)
   │                 │              │
   └─────────────────┴──────────────┘
Tous les états actifs → FAILED (errorKind, message, log brut) | CANCELLED (supprimé de la liste)
```

- `POST_PROCESSING` = fusion FFmpeg / conversion audio / intégration sous-titres.
- `FINALIZING` = copie vers le dossier final + vérification.
- Toute transition est écrite en base **avant** l'action physique (ex. : écrire PAUSED puis tuer le process). Le code
  qui gère la fin du process lit l'intention (pause / annulation / réelle erreur) au lieu de la deviner.
- `EXTRACTING` remplace le « placeholder » actuel du mode rapide : la carte existe tout de suite, l'extraction fait partie
  du cycle de vie normal.

### 6.4 Réconciliation au démarrage

À chaque démarrage du process (et au démarrage du job/service) :

- `EXTRACTING`, `DOWNLOADING`, `POST_PROCESSING` sans process vivant → remis en `QUEUED` en conservant la progression
  et les fichiers partiels.
- `FINALIZING` → si le fichier final existe et a la bonne taille : `COMPLETED` ; sinon on relance la copie depuis le
  fichier de travail.
- `COMPLETED` dont le fichier n'est plus accessible → signalé dans l'UI (« fichier introuvable » + re-télécharger),
  pas d'action automatique.
- Les fichiers de travail orphelins (aucune ligne en base) sont supprimés.
- Si des téléchargements sont en `QUEUED`/`WAITING`, le scheduler est relancé.
- Après redémarrage du téléphone : `RECEIVE_BOOT_COMPLETED` (ou persistance des jobs) relance la file.

### 6.5 Fichiers

- Dossier de travail : `getExternalFilesDir(null)/downloads/<id>/` (privé à l'app, **non purgeable**, gros volumes OK).
  Plus rien dans `cacheDir`.
- Nommage par identifiant (`<id>.%(ext)s`), jamais par titre. Le titre ne sert qu'au nom final.
- Le chemin final produit par yt-dlp est **lu**, pas deviné : `--print after_move:filepath` (ou équivalent) ; le
  `.part`, les sous-titres et les flux intermédiaires ne peuvent plus être pris pour le résultat.
- Finalisation : copie vers le dossier choisi (SAF) ou `Download/Grabit/<Source>/` (MediaStore), avec progression,
  **vérification de la taille**, puis suppression du fichier de travail. Si la copie échoue, le fichier de travail est
  conservé, l'état passe en `FAILED(STORAGE)` avec action « Réessayer la finalisation ». On ne jette jamais les octets.
- Gestion des noms en double (« Titre (2).mp4 ») et caractères interdits.
- Corriger le double dossier : si le dossier choisi s'appelle déjà « Grabit », ne pas en recréer un dedans.
- Réglage existant « masquer de la galerie » (.nomedia) conservé.
- Espace disque : vérifier l'espace libre avant de démarrer quand la taille est connue ; `WAITING(STORAGE)` si plein.

### 6.6 Progression

- yt-dlp lancé avec un `--progress-template` qui donne octets téléchargés / total / vitesse / ETA **par flux**, et les
  tailles des formats demandés connues à l'extraction → pourcentage global pondéré par la taille réelle de chaque flux.
  Fin du découpage arbitraire 50/50.
- Reprise : la progression repart des octets déjà présents, sans retour à 0 ni blocage.
- Flux en mémoire (`StateFlow`) limité à ~4 mises à jour/s ; écriture en base au plus toutes les ~2 s et à chaque
  changement d'état. Plus de `runBlocking` dans le callback.
- HLS/DASH en fragments : afficher fragments ou octets selon ce que yt-dlp fournit ; ne jamais afficher de valeur
  négative ou supérieure à 100 %.

### 6.7 Pause, reprise, annulation, réessai

- Pause : état PAUSED écrit, puis process yt-dlp détruit. Les fichiers partiels restent.
- Reprise : ré-extraction (les URLs de CDN expirent) avec **le même format** et le même gabarit de sortie, `--continue`
  reprend les `.part`. Si le format exact n'existe plus, reprendre au format le plus proche et l'indiquer.
- Annulation : process détruit, fichiers de travail supprimés, ligne supprimée (avec « Annuler » 5 s dans l'UI).
- Réessai automatique selon le type d'erreur (§6.8), avec délai exponentiel (ex. 5 s, 30 s, 2 min). Réessai manuel
  toujours possible.

### 6.8 Erreurs

Classification de la sortie yt-dlp / système en types, chacun avec message FR/EN, politique de réessai et action :

| Type | Exemples | Auto-réessai | Action proposée |
|---|---|---|---|
| NETWORK | DNS, timeout, connexion coupée | Oui, attend le réseau | — |
| EXPIRED | HTTP 403 sur CDN, URL expirée | Oui (ré-extraction) | — |
| BOT_CHECK / LOGIN_REQUIRED | « Sign in to confirm you're not a bot », contenu privé / âge | Une fois après mise à jour du moteur | « Ouvrir dans le navigateur et se connecter » (chantier 3) |
| GEO | Non disponible dans votre pays | Non | — |
| UNSUPPORTED | Site / URL non supporté | Une fois après mise à jour du moteur | Signaler |
| FORMAT_UNAVAILABLE | Format demandé absent | Oui, format le plus proche | Choisir un autre format |
| STORAGE | Disque plein, permission dossier perdue | Non (attend l'espace) | Choisir un dossier / libérer de l'espace |
| ENGINE | yt-dlp/FFmpeg pas initialisé ou corrompu | Oui après réinit/mise à jour | — |
| UNKNOWN | Le reste | Oui, 2 fois | Voir les détails |

- Les ~200 dernières lignes de log de chaque téléchargement sont conservées (base ou fichier) et visibles via
  « Détails » sur la carte, avec « Copier » pour le support.
- Plus aucun `catch` vide dans le moteur.

### 6.9 Moteur yt-dlp

- Mettre à jour `youtubedl-android` vers la dernière version publiée et vérifier ce qu'elle impose aujourd'hui pour
  YouTube (moteur JavaScript requis par yt-dlp récent, jetons anti-bot / PO token, clients alternatifs). Le builder
  investigue l'état actuel et choisit la solution qui marche sur Android ; le résultat attendu est : YouTube
  télécharge de façon fiable, y compris en 1080p+.
- Mises à jour du moteur : **verrou** — pas de mise à jour pendant un téléchargement actif ; les nouveaux
  téléchargements attendent la fin d'une mise à jour en cours. Plus de mise à jour systématique à chaque démarrage ;
  conserver le worker périodique (12 h) + mise à jour opportuniste quand une erreur UNSUPPORTED/BOT_CHECK survient.
- Canal stable par défaut, option « nightly » dans les réglages avancés.
- Réglages > À propos : version de yt-dlp, date de dernière mise à jour, bouton « Mettre à jour maintenant ».
- L'échec d'initialisation ou de mise à jour est visible (bannière), jamais silencieux.

### 6.10 Entrée « cookies / identité »

- Le moteur accepte, par téléchargement, un fichier de cookies (format Netscape) et un User-Agent. Pas d'UI dans ce
  chantier ; le navigateur (chantier 3) l'alimentera. Les cookies sont stockés dans le stockage privé de l'app et
  supprimés à la fin du téléchargement.

### 6.11 Formats et compatibilité de lecture

- Par défaut, **compatibilité d'abord** : tri yt-dlp privilégiant H.264 + AAC en MP4 à la meilleure résolution
  disponible (ex. `-S vcodec:h264,res,acodec:m4a` + `--merge-output-format mp4`).
- Si l'utilisateur choisit un format VP9/AV1 (ou un réglage « qualité maximale »), vérifier via `MediaCodecList` que
  l'appareil le décode ; sinon prévenir avant de lancer.
- Audio seul : MP3 (actuel) + M4A/Opus en option, comme le format picker existant.
- Le format picker existant (Preview) est conservé ; seule la logique par défaut change.

### 6.12 Contrat avec l'UI et le lecteur

- Carte COMPLETED → lit **uniquement** le fichier local. Si le fichier est introuvable ou illisible : dialogue avec la
  raison et deux choix, « Streamer depuis la source » / « Re-télécharger ». Le repli silencieux de `PlayerActivity`
  est supprimé.
- Carte en cours → action explicite « Regarder pendant le téléchargement » (streaming assumé, libellé clair). Plus de
  streaming pour FAILED.
- La carte affiche les vrais états : En file, Analyse…, Téléchargement (%, vitesse, temps restant), Finalisation…,
  En pause, En attente du réseau / du Wi-Fi / d'espace, Échec (raison + Réessayer + Détails), Terminé.
- Glisser pour supprimer un téléchargement non terminé : confirmation ou « Annuler ».
- Performance : la progression est observée par carte (pas au niveau de l'écran d'accueil), listes avec `key`, aucun
  filtrage recalculé à chaque recomposition, aucune lecture DataStore bloquante sur le thread principal.

### 6.13 Notifications

- Une notification de groupe + une par téléchargement actif (progression, vitesse), actions Pause / Reprendre / Annuler.
- Notification de fin : « X téléchargements terminés » avec action Ouvrir (étape 5.3 de la roadmap).
- Notification d'échec avec action Réessayer.

### 6.14 Langues (toute l'app)

- Extraire **tous** les textes de l'UI (aujourd'hui en dur dans le code Compose, ~1 seule ressource) vers
  `res/values/strings.xml` (anglais, par défaut) et `res/values-fr/strings.xml`.
- La langue suit celle du téléphone ; sélecteur de langue dans les réglages (API de langue par app, `locales_config`).
- Formats de nombres/tailles/dates localisés. Pluriels via `plurals`.
- Messages d'erreur du moteur (§6.8) inclus.

### 6.15 Nettoyage lié

- Supprimer le mot de passe de keystore par défaut `"grabit2026"` de `app/build.gradle.kts` (secrets uniquement par
  variables d'environnement / secrets CI) et changer le mot de passe du keystore.
- `git rm` de `hs_err_pid47380.log` et `replay_pid47380.log` ; ajouter `hs_err_pid*`, `replay_pid*`, `*.log` au
  `.gitignore`.
- CI : `fetch-depth: 0` pour que `versionCode` (compte de commits) soit correct.
- Sauvegarde Android : exclure la base des téléchargements et les URIs de la sauvegarde/restauration (ou valider les
  fichiers à la restauration).

### 6.16 Stabilisation des fonctionnalités existantes (demandé par l'utilisateur)

Objectif : que **tout ce qui existe déjà** soit stable et fluide avant le chantier streaming. Pas de nouvelles
fonctionnalités ici (elles vont aux chantiers 2 et 3), uniquement les bugs de l'audit :

- **Lecteur** : focus audio + pause quand le casque est débranché ; Réessayer qui fonctionne (ré-extraction) ; PiP
  seulement pendant la lecture, icônes PiP à jour ; un seul lecteur à la fois (`onNewIntent`, `taskAffinity`) ;
  `PlayerView` correctement détaché ; écran gardé allumé pendant la lecture ; décodage avec repli logiciel
  (`setEnableDecoderFallback`).
- **Navigateur** : ne plus effacer les cookies à chaque « Grab » ; une seule WebView conservée (plus de fuite au retour
  à l'accueil, historique gardé) ; plein écran vidéo web (`onShowCustomView`) ; `setDownloadListener` ; cadenas
  seulement en https ; corriger les faux positifs du bloqueur (`t.co`, `.*oad=`, mots-clés dans la query string) ;
  supprimer le script lourd `setInterval(500)` + MutationObserver ou le limiter fortement ; remettre `playbackRate`.
- **Accueil** : pas de retour en haut de liste à chaque changement ; « Ouvrir le dossier », partager et ouvrir qui
  fonctionnent pour tous les types de chemins (FileProvider) ; filtrage mémorisé.
- **App** : plus de `runBlocking` sur le thread principal (`MainActivity`, `ShareReceiverActivity`) ; verrouillage de
  l'app aussi au retour au premier plan, pas de nouvelle demande à la rotation ; vérification de mise à jour une seule
  fois par lancement, receiver et curseur sans fuite ; mise à jour APK : distinguer échec/succès du téléchargement,
  vérifier `canRequestPackageInstalls` ; Safe Zone et verrouillage qui ne s'ouvrent pas sans protection si la
  biométrie est indisponible (repli sur le code de l'appareil) ; détection presse-papier par vrai test de domaine.
- **Build** : règles R8 resserrées (plus de keep global de `androidx.media3.**`, `compose.foundation.**`,
  `com.raouf.grabit.**` quand ce n'est pas nécessaire) en vérifiant que Python/yt-dlp démarrent toujours en release ;
  `network_security_config` soit branché soit supprimé.

Le lecteur avancé (gestes, **volume jusqu'à 200 %** comme le demande l'utilisateur, épisodes, sous-titres en ligne…)
reste le chantier 2.

## 7. Tests et vérification

- Tests unitaires (aujourd'hui il n'y en a aucun) : machine à états, réconciliation, calcul de progression, classification
  des erreurs, nommage des fichiers.
- Tests manuels sur le Pixel 7 Pro (adb), scénario minimum :
  1. YouTube 1080p, Facebook, Instagram, TikTok, X, un site HLS.
  2. Quitter l'app pendant un téléchargement ; tuer l'app (`am kill`) ; redémarrer le téléphone → reprise.
  3. Mode avion pendant un téléchargement → attente → reprise sans retour à 0.
  4. Pause/reprise 5 fois de suite sur la même vidéo, pendant la vidéo puis pendant l'audio.
  5. 6 téléchargements en même temps (limite 3) ; deux vidéos au même titre.
  6. Ouvrir chaque téléchargement terminé → lecture locale, jamais de streaming.
  7. Dossier SAF retiré / plein → erreur claire, octets conservés.
  8. App en français et en anglais.

## 7 bis. Périmètre « Grab'it Full » (ajouté le 2026-12-23)

Demande de l'utilisateur : un downloader qui prend tout, rapide, avec VPN, bloqueur de pub et outils de confort.
Grab'it d'abord ; Grab'it Stream sera une app séparée, plus tard. Les choix techniques ci-dessous sont proposés par
l'auteur de la spec.

**Socle multi-moteurs (à faire avant la tâche 8 du plan).** `DownloadEngine` ne dépend pas de yt-dlp : il pilote une
interface de moteur commune (préparer, télécharger, arrêter, reprendre). Trois implémentations :

1. **Médias** : yt-dlp, fragments en parallèle, playlists, lives.
2. **Fichiers directs** : HTTP(S) multi-connexions, reprise, miroirs, somme de contrôle si fournie.
   *Fait le 2026-12-25* (`engine/direct/`) : jusqu'à 8 connexions, moins si le serveur refuse ; le début arrive d'abord,
   puis la fin (index de certains MP4), pour regarder pendant le téléchargement ; `.pieces` note les morceaux présents
   (reprise après arrêt de l'app, seulement ce qui est forcé sur disque après une coupure de courant) ; fichier changé
   sur le serveur = on recommence ; limite de vitesse commune à toutes les connexions. Tous types de fichiers, rangés
   dans `Files`, filtre « Autres ». *Pas fait : miroirs.*
3. **Torrent** : libtorrent ; magnets et `.torrent`, choix des fichiers, DHT/PEX/trackers/UPnP, téléchargement
   séquentiel pour lire pendant le téléchargement, limites d'envoi et de partage réglables.
   *Fait le 2026-12-25* (`engine/torrent/`, libtorrent4j 2.1.0-39) : un téléchargement par fichier choisi, rassemblés
   sous le nom du torrent ; le moteur ne tourne que s'il y a un torrent en cours ; ordre réglé par priorités (la suite
   immédiate, la fin du fichier, puis le reste) pour regarder pendant l'arrivée ; envoi limité (500 Ko/s par défaut).
   Écriture « posix » obligatoire : l'autre mode détourne les signaux dont la machine virtuelle a besoin. Après une
   interruption, tout est relu avant d'être livré. Pas de partage après la fin (le fichier est rangé ailleurs).
   *Pas vérifié : un vrai torrent d'internet, le réseau de développement les bloque.*

**Éditions.** Une base de code, deux variantes : Full (hors Play Store, tout inclus) et Play (sans yt-dlp, sans mise à
jour intégrée, sans blocage global). Aucune fonction cachée ou déblocable dans l'édition Play. Relire les règles Google
avant toute publication.

**Confort, après les trois moteurs :**

- Navigateur intégré : détection des médias, connexion aux sites, blocage de pub par listes de filtres à jour.
- VPN (Full) : import d'une config WireGuard, coupure des téléchargements si le tunnel tombe, option « torrents
  seulement sous VPN ». Pas de serveurs VPN exploités par nous.
- Blocage de pub global par DNS (Full, option). Android n'accepte qu'un `VpnService` actif : il partage le tunnel du VPN.
- File avec priorités, planification, limite de vitesse, Wi-Fi ou charge seulement, ajout de liens en lot.
- Extraction d'archives, conversion, dossier privé verrouillé, doublons, nettoyage du stockage, envoi vers la TV.

**Gros et longs téléchargements.** Plusieurs Go et plusieurs heures, écran éteint : reprise après pause, coupure réseau,
arrêt de l'app ou redémarrage, sans repartir de zéro. À valider sur appareil réel, pas seulement en tests JVM. Prévoir
la limite de 4 Go par fichier des cartes SD en FAT32 (message clair avant de copier).

**Partage entre deux Grab'it (après les trois moteurs), à très haute vitesse.** Direct d'appareil à appareil, sans
Internet : même réseau local, sinon Wi-Fi Direct. Appairage par QR code, accord explicite du destinataire, transfert
chiffré, reprise après coupure, vérification d'intégrité. Contenu : fichiers, file de liens, playlists ; jamais les
cookies ni les identifiants. Débits mesurés sur appareils réels avant toute annonce.

**Lecteur (demandé le 2026-12-23).** Remplace les commandes par défaut : gestes (avance rapide, luminosité, volume),
vitesse, sous-titres, piste audio, verrouillage, rotation, remplissage, reprise là où on s'était arrêté, priorité audio
face aux autres apps. Ensuite : écoute en arrière-plan avec notification, file de lecture, minuterie de sommeil.

**Regarder pendant le téléchargement (demandé le 2026-12-25).** « Regarder » lit ce qui est déjà arrivé, attend quand on
rattrape le téléchargement et repart seul. La barre montre jusqu'où c'est disponible. Si le début du fichier n'est pas
lisible, lecture depuis le site. Dès que le téléchargement finit, passage au fichier local, à la même position et sans
rien toucher.

**Playlists des sites (demandé le 2026-12-25).** Un lien de playlist, d'album ou de chaîne montre tout son contenu : on
choisit les vidéos, puis une qualité ou « Son seul » pour toute la liste. Ce qui est déjà sur le téléphone est décoché. Une
vidéo ouverte depuis une playlist s'ouvre seule, avec un bouton vers la liste entière.

**Couverture des sites (demandé le 2026-12-23).** Viser presque tout : réseaux sociaux, LinkedIn, sites vidéo et audio,
posts à plusieurs médias, images. Un tableau de sites essayés pour de vrai avec le résultat ; ce qui échoue l'annonce
clairement. Le contenu privé passe par la connexion du compte de l'utilisateur dans le navigateur intégré.

**Recherche et réglages (demandé le 2026-12-23).** Recherche de vidéos depuis l'app en plus de la recherche dans les
téléchargements ; réglages regroupés et complétés (qualité, son, dossier, réseau, file, lecteur, moteur, stockage).

**Exclus :** contournement de DRM, sources ou catalogues pirates intégrés.

**Ordre :** socle → fichiers directs → torrents → partage entre appareils → navigateur et bloqueur → VPN →
autres outils.

## 8. Laissé au builder

- Découpage exact des classes, noms, structure des modules.
- Mécanisme précis de sérialisation (Mutex vs acteur).
- Format exact du `--progress-template` et du stockage des logs.
- Solution technique YouTube (moteur JS / PO token / client) tant que le résultat de §6.9 est atteint.
- Détail visuel des cartes et notifications (dans le style actuel de l'app ; refonte visuelle hors périmètre).
