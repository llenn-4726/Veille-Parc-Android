# Veille-Parc pour Android

*[English version](README.md)*

Application Android pour [Veille-Parc](https://github.com/llenn-4726/Veille-Parc-Linux-Win), la console de supervision du parc informatique de l'établissement. Elle fait deux choses :

- **Parc :** affiche les ordinateurs, leur état (en ligne / déconnecté), processeur, RAM et disque, et les alertes en cours, depuis la console admin. Lecture seule : le téléphone ne peut rien modifier dans la console. La vue se met à jour toutes les 10 secondes tant qu'elle est ouverte.
- **Ce téléphone :** envoie à la console la batterie, la RAM, le stockage et l'adresse Wi-Fi du téléphone toutes les 5 secondes, comme les clients Linux et Windows. Le téléphone apparaît alors dans la console avec l'étiquette **TÉLÉPHONE**. Android ne permet pas aux applis de lire l'utilisation du processeur : elle n'est donc pas envoyée.

L'interface est en anglais, ou en français quand le téléphone est en français. Android 8.0 ou plus récent.

## Installation

1. Sur le téléphone, télécharge `Veille-Parc.apk` depuis la [version latest](https://github.com/llenn-4726/Veille-Parc-Android/releases/tag/latest).
2. Ouvre-le. La première fois, Android demande d'autoriser l'installation d'applis depuis cette source (le navigateur ou l'appli Fichiers).

## Connexion à la console

La console admin doit être une version avec l'accès téléphone (voir le dépôt principal).

1. Sur l'ordinateur admin, ouvre Veille-Parc et connecte-toi. Va dans **Associer un client** et clique sur **Activer l'accès téléphone**. La carte **Application téléphone** affiche l'adresse (`IP:38741`) et le **code d'accès téléphone**.
2. Dans l'appli, ouvre **Réglages** : saisis l'adresse et le code d'accès téléphone, puis appuie sur **Tester la connexion** et **Enregistrer**.
3. Pour envoyer aussi les mesures du téléphone, saisis le **code d'association** (Associer un client, étape 2) dans Réglages, puis active **Envoyer les mesures de ce téléphone** dans **Ce téléphone**. Android affiche une notification discrète permanente pendant l'envoi ; l'envoi reprend après un redémarrage.

Le téléphone doit être sur le même réseau local (Wi-Fi) que l'ordinateur admin, et le port TCP 38741 doit être autorisé dans le pare-feu de l'ordinateur admin.

En cas de problème, l'appli explique quoi et comment corriger : accès téléphone désactivé, code refusé, console injoignable ou qui ne répond pas, console trop ancienne.

## Sécurité

- Les deux codes sont distincts. Le code d'accès téléphone ouvre la vue du parc en lecture seule ; le code d'association permet seulement d'envoyer des rapports. Dans la console, l'accès téléphone est désactivé par défaut, peut être coupé à tout moment, et **Nouveau code** révoque l'ancien. Les codes refusés sont journalisés.
- La console utilise HTTP simple sur le réseau local : l'appli autorise donc le trafic non chiffré. Utilise-la uniquement sur un réseau local de confiance, jamais via Internet.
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
| Mesures de ce téléphone | `POST /api/report` (même corps que les clients ordinateurs, plus `deviceKind: "phone"`, `batteryPercent`, `batteryCharging`) | code d'association |

`403` signifie que l'accès téléphone est désactivé, `401` que le code est refusé.
