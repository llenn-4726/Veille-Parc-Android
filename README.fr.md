# Veille-Parc pour Android

*[English version](README.md)*

Application Android pour [Veille-Parc](https://github.com/llenn-4726/Veille-Parc-Linux-Win), la console de supervision du parc informatique de l'établissement. Elle fait deux choses :

- **Parc :** affiche les ordinateurs, leur état (en ligne / déconnecté), emplacement, maintenance, processeur, RAM et disque, et les alertes en cours, depuis la console admin. Lecture seule : le téléphone ne peut rien modifier dans la console. La vue se met à jour toutes les 10 secondes tant qu'elle est ouverte.
- **Ce téléphone :** envoie à la console la batterie, la RAM, le stockage et l'adresse Wi-Fi du téléphone toutes les 5 secondes, comme les clients Linux et Windows. Le téléphone apparaît alors dans la console avec l'étiquette **TÉLÉPHONE**. Android ne permet pas aux applis de lire l'utilisation du processeur : elle n'est donc pas envoyée.

L'interface est en anglais, ou en français quand le téléphone est en français. Android 8.0 ou plus récent.

## Installation

1. Sur le téléphone, télécharge `Veille-Parc.apk` depuis la [version latest](https://github.com/llenn-4726/Veille-Parc-Android/releases/tag/latest).
2. Ouvre-le. La première fois, Android demande d'autoriser l'installation d'applis depuis cette source (le navigateur ou l'appli Fichiers).

## Connexion à la console

La console admin doit être une version avec l'accès téléphone (voir le dépôt principal).

1. Sur l'ordinateur admin, ouvre Veille-Parc et connecte-toi. Va dans **Associer un client**, clique sur **Activer l'accès téléphone**, puis sur **Ajouter un téléphone** (console 0.4.0 et suivantes). Donne un nom et une durée de validité au téléphone : la console affiche son code une seule fois, avec un QR code.
2. Dans l'appli, ouvre **Réglages** et appuie sur **Scanner un QR code d'association**. L'appli ne demande la caméra qu'à ce moment-là. Ouvrir le lien `veilleparc://pair` sur le téléphone, ou le copier puis appuyer sur **Coller un lien**, fonctionne aussi. L'appli affiche l'adresse, le nom du téléphone et l'empreinte du certificat ; appuie sur **Se connecter**. Le certificat est épinglé tout de suite, car l'empreinte vient de l'écran de la console.
3. Pour envoyer aussi les mesures du téléphone, saisis le **code d'association** (Associer un client, étape 2) dans Réglages, puis active **Envoyer les mesures de ce téléphone** dans **Ce téléphone**. Android affiche une notification discrète permanente pendant l'envoi ; l'envoi reprend après un redémarrage.

Avec une console plus ancienne, saisis l'adresse et le code d'accès téléphone à la main dans **Réglages**, puis appuie sur **Tester la connexion**. Avec une adresse HTTPS (`https://IP:38742`, console 0.3.0 et suivantes), l'appli affiche l'empreinte du certificat de la console : vérifie qu'elle correspond à celle de la console, puis appuie sur **Les empreintes correspondent : faire confiance**. Appuie sur **Enregistrer**.

Le téléphone doit être sur le même réseau local (Wi-Fi) que l'ordinateur admin, ou sur un VPN comme WireGuard ou Tailscale, et les ports TCP 38741 et 38742 doivent être autorisés dans le pare-feu de l'ordinateur admin. Depuis d'autres réseaux, la console ne répond que si **Autoriser les téléphones hors du réseau local** est activé, et uniquement en HTTPS (voir [Accès distant](https://github.com/llenn-4726/Veille-Parc-Linux-Win/blob/main/docs/remote-access.fr.md)).

En cas de problème, l'appli explique quoi et comment corriger : accès téléphone désactivé, réseau local uniquement, HTTPS obligatoire, certificat changé, code refusé ou expiré, mesures chiffrées obligatoires, console injoignable ou qui ne répond pas, console trop ancienne.

## Sécurité

- Les deux codes sont distincts. Le code du téléphone ouvre la vue du parc en lecture seule ; le code d'association permet seulement d'envoyer des rapports. Avec la console 0.4.0 et suivantes, chaque téléphone a son propre code, qui peut expirer et être révoqué sans toucher aux autres téléphones ; la console n'en garde qu'une empreinte. L'accès téléphone est désactivé par défaut et peut être coupé à tout moment. Les codes refusés sont journalisés.
- Un lien d'association remplace l'adresse de la console et le code, et n'importe quelle appli ou page web peut ouvrir un lien `veilleparc://` : l'appli demande donc toujours confirmation avant de l'utiliser.
- **HTTPS avec certificat épinglé :** la console crée son propre certificat auto-signé. À la première connexion HTTPS, l'appli affiche son empreinte SHA-256 ; une fois acceptée, l'appli refuse tout autre certificat pour cette adresse, même signé par une autorité publique. Si le certificat a été remplacé volontairement dans la console, **Oublier ce certificat** dans Réglages permet d'accepter le nouveau. Changer d'adresse l'oublie aussi.
- **Mesures chiffrées :** avec une adresse HTTPS et un certificat de confiance, les mesures de ce téléphone passent aussi en HTTPS sur le port 38742 (console 0.4.0 et suivantes), et **Ce téléphone** affiche *chiffré (HTTPS)*. L'appli ne les envoie en HTTP simple sur le port 38741 que si la console épinglée répond qu'elle n'a pas de point d'accès HTTPS pour les rapports (console antérieure à 0.4.0). Si la console refuse les rapports en HTTP simple, l'appli l'indique. La vue du parc avec une adresse HTTP simple ne fonctionne que sur le réseau local.
- Les codes sont enregistrés dans le stockage privé de l'appli et exclus des sauvegardes Android.

## Compiler depuis les sources

Nécessite le JDK 17 et le SDK Android (plateforme 35).

```sh
./gradlew testDebugUnitTest   # tests unitaires
./gradlew assembleDebug       # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease     # signé avec ANDROID_KEYSTORE_FILE / ANDROID_KEYSTORE_PASSWORD / ANDROID_KEY_ALIAS / ANDROID_KEY_PASSWORD, sinon avec la clé de debug
```

GitHub Actions lance les tests et publie un APK signé dans la version `latest` à chaque push sur `main`. La clé de signature est dans les secrets du dépôt `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS` et `ANDROID_KEY_PASSWORD`. Garde une copie de la clé : sans elle, les versions suivantes ne pourront pas s'installer par-dessus l'actuelle.

## Échanges avec la console

| Quoi | Requête | Code |
| --- | --- | --- |
| Vue du parc | `GET /api/mobile/overview` | code d'accès téléphone, `Authorization: Bearer …` |
| Mesures de ce téléphone | `POST /api/report` sur le port 38742 en HTTPS, ou 38741 pour les consoles plus anciennes (même corps que les clients ordinateurs, plus `deviceKind: "phone"`, `batteryPercent`, `batteryCharging`, `agentKind: "android"` et `agentVersion`) | code d'association |

Le lien d'association est `veilleparc://pair?v=1&host=IP&port=38741&tls=38742&fp=<SHA-256, 64 chiffres hexadécimaux>&code=<code du téléphone>&name=<nom du téléphone>` ; `tls` et `fp` sont absents quand le point d'accès HTTPS de la console est désactivé.

La vue du parc utilise `https://IP:38742` ou `http://IP:38741`. `401` signifie que le code est refusé ; avec la console 0.4.0 et suivantes, `{"error":"expired"}` signifie que le code du téléphone a expiré. `403` est accompagné de `{"error": …}` : `disabled` (accès téléphone désactivé), `lan-only` (requête hors du réseau local) ou `https-required` (HTTP simple hors du réseau local). Avec la console 0.3.0 et suivantes, la vue contient aussi `profiles` (l'emplacement affiché sur chaque carte) et `maintenance` (appareils en maintenance planifiée, qui ne déclenchent pas d'alerte hors ligne).
