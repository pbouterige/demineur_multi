# Démineur Multijoueur

Un jeu de démineur classique avec support multijoueur en ligne utilisant un serveur WebSocket local.

## Fonctionnalités

- ✅ Démineur classique avec style Windows
- ✅ Multijoueur collaboratif en temps réel via Firebase
- ✅ Configuration personnalisée (taille de grille, nombre de bombes)
- ✅ Compteur de bombes restantes et timer
- ✅ Sauvegarde automatique des parties
- ✅ Nettoyage automatique des parties inactives (> 1 mois)

## Mode serveur WebSocket local

L'application utilise désormais un serveur WebSocket local pour la synchronisation multijoueur. Pour développer et tester :

- Démarrez le serveur Node inclus dans `server/` :

```powershell
cd server
npm install
npm start
```

- Sur l'émulateur Android, l'adresse `10.0.2.2:8080` est utilisée par défaut.
- Sur un appareil physique, mettez à jour `WebSocketService.SERVER_URL` avec l'IP de votre machine.

Les instructions Firebase ont été retirées : toute synchronisation passe par le serveur WebSocket local.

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

