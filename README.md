# Démineur Multijoueur

Un jeu de démineur classique avec support multijoueur en ligne utilisant Firebase.

## Fonctionnalités

- ✅ Démineur classique avec style Windows
- ✅ Multijoueur collaboratif en temps réel via Firebase
- ✅ Configuration personnalisée (taille de grille, nombre de bombes)
- ✅ Compteur de bombes restantes et timer
- ✅ Sauvegarde automatique des parties
- ✅ Nettoyage automatique des parties inactives (> 1 mois)

## Configuration Firebase

### 1. Créer un projet Firebase

1. Allez sur [Firebase Console](https://console.firebase.google.com/)
2. Créez un nouveau projet ou utilisez un projet existant
3. Ajoutez une application Android avec le package name : `com.example.demineur_multi`

### 2. Télécharger google-services.json

1. Dans la console Firebase, téléchargez le fichier `google-services.json`
2. Placez-le dans le dossier `app/` du projet (au même niveau que `build.gradle.kts`)

### 3. Activer Firestore

1. Dans la console Firebase, allez dans "Firestore Database"
2. Créez une base de données en mode "Test" (pour le développement)
3. Configurez les règles de sécurité :

```javascript
rules_version = '2';
service cloud.firestore {
  match /databases/{database}/documents {
    match /games/{gameId} {
      allow read, write: if true; // Pour le développement - à sécuriser en production
    }
  }
}
```

### 4. Activer l'authentification (optionnel)

Pour une version plus sécurisée, vous pouvez activer l'authentification anonyme dans Firebase.

## Structure du projet

- `MenuActivity` : Écran de menu pour créer/rejoindre une partie
- `GameActivity` : Écran de jeu principal avec la grille
- `GameEngine` : Logique de jeu (génération de mines, révélation, etc.)
- `FirebaseService` : Service pour la synchronisation multijoueur
- `model/` : Modèles de données (Game, Cell, Player)

## Utilisation

1. Lancez l'application
2. Entrez votre nom
3. Créez une partie ou rejoignez une partie existante
4. Cliquez sur une case pour la révéler
5. Appuyez longuement sur une case pour placer/enlever un drapeau
6. Jouez en collaboration avec d'autres joueurs !

## Notes

- Les parties sont sauvegardées automatiquement
- Les parties inactives depuis plus d'1 mois sont supprimées automatiquement
- Le style est inspiré du démineur Windows classique

