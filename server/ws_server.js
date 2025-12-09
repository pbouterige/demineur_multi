const WebSocket = require('ws');
const { v4: uuidv4 } = require('uuid');

const wss = new WebSocket.Server({ host: '0.0.0.0', port: 8080 });
console.log('WebSocket server listening on ws://0.0.0.0:8080');

const games = {};
const subscribers = {};

// --- UTILITAIRES ---

function send(ws, obj) {
  if (ws.readyState === WebSocket.OPEN) {
    ws.send(JSON.stringify(obj));
  }
}

function broadcast(gameId, obj) {
  const subs = subscribers[gameId];
  if (!subs) return;
  subs.forEach(ws => send(ws, obj));
}

// Calcule les chiffres (adjacentMines) pour toute la grille
function calculateNumbers(game) {
  const { rows, cols, cells } = game;
  const directions = [
    [-1, -1], [-1, 0], [-1, 1],
    [0, -1],           [0, 1],
    [1, -1],  [1, 0],  [1, 1]
  ];

  for (let r = 0; r < rows; r++) {
    for (let c = 0; c < cols; c++) {
      const key = `${r}_${c}`;
      const cell = cells[key];
      if (cell.isMine) {
        cell.adjacentMines = -1; // convention pour mine
        continue;
      }

      let count = 0;
      directions.forEach(([dr, dc]) => {
        const nr = r + dr;
        const nc = c + dc;
        const nKey = `${nr}_${nc}`;
        if (cells[nKey] && cells[nKey].isMine) {
          count++;
        }
      });
      cell.adjacentMines = count;
    }
  }
}

// Initialisation simple (aléatoire pur)
function generateRandomMines(game) {
  const { rows, cols, totalMines, cells } = game;
  let minesPlaced = 0;
  
  // Reset mines
  Object.values(cells).forEach(c => c.isMine = false);

  while (minesPlaced < totalMines) {
    const r = Math.floor(Math.random() * rows);
    const c = Math.floor(Math.random() * cols);
    const key = `${r}_${c}`;
    if (!cells[key].isMine) {
      cells[key].isMine = true;
      minesPlaced++;
    }
  }
  calculateNumbers(game);
}

// LOGIQUE DU PREMIER CLIC : Déplace les mines de la zone cliquée
function ensureSafeStart(game, startRow, startCol) {
  const { rows, cols, cells } = game;
  
  // 1. Identifier la "Zone de sécurité" (case cliquée + voisins)
  // On veut que la case cliquée soit un "0", donc aucun voisin ne doit être une mine.
  const safeKeys = new Set();
  for (let r = startRow - 1; r <= startRow + 1; r++) {
    for (let c = startCol - 1; c <= startCol + 1; c++) {
      if (r >= 0 && r < rows && c >= 0 && c < cols) {
        safeKeys.add(`${r}_${c}`);
      }
    }
  }

  // 2. Collecter les mines qui sont mal placées (dans la zone safe)
  let minesToRelocate = 0;
  safeKeys.forEach(key => {
    if (cells[key].isMine) {
      cells[key].isMine = false;
      minesToRelocate++;
    }
  });

  // 3. Replacer ces mines ailleurs (hors de la zone safe et sur des cases vides)
  while (minesToRelocate > 0) {
    const r = Math.floor(Math.random() * rows);
    const c = Math.floor(Math.random() * cols);
    const key = `${r}_${c}`;

    // Si ce n'est pas dans la zone safe et que ce n'est pas déjà une mine
    if (!safeKeys.has(key) && !cells[key].isMine) {
      cells[key].isMine = true;
      minesToRelocate--;
    }
  }

  // 4. Recalculer tous les chiffres car les mines ont bougé
  calculateNumbers(game);
  
  game.firstSafeClickDone = true;
  console.log(`Partie ${game.id} : Mines déplacées pour démarrage safe.`);
}

// Propagation récursive (Flood Fill) pour ouvrir les zones vides
function revealCellRecursive(game, r, c, visited = new Set()) {
  const key = `${r}_${c}`;
  if (visited.has(key)) return;
  visited.add(key);

  const cell = game.cells[key];
  if (!cell || cell.isRevealed || cell.isFlagged) return;

  // On révèle la case
  cell.isRevealed = true;

  // Si c'est un zéro (case vide), on ouvre récursivement les voisins
  if (cell.adjacentMines === 0 && !cell.isMine) {
    const directions = [
      [-1, -1], [-1, 0], [-1, 1],
      [0, -1],           [0, 1],
      [1, -1],  [1, 0],  [1, 1]
    ];
    directions.forEach(([dr, dc]) => {
      const nr = r + dr;
      const nc = c + dc;
      if (game.cells[`${nr}_${nc}`]) {
        revealCellRecursive(game, nr, nc, visited);
      }
    });
  }
}

// --- SERVEUR ---

wss.on('connection', function connection(ws) {
  ws.on('message', function incoming(message) {
    try {
      const msg = JSON.parse(message);
      const type = msg.type;
      const reqId = msg.reqId;

      if (type === 'create') {
        const id = uuidv4();
        const rows = msg.rows || 10;
        const cols = msg.cols || 10;
        const totalMines = msg.totalMines || 10;
        
        const cells = {};
        for (let r = 0; r < rows; r++) {
          for (let c = 0; c < cols; c++) {
            cells[`${r}_${c}`] = { 
              row: r, col: c, 
              isMine: false, isRevealed: false, isFlagged: false, adjacentMines: 0 
            };
          }
        }

        const game = {
          id,
          name: msg.name || 'Partie',
          rows, cols, totalMines,
          cells,
          players: [msg.creator || { id: 'unknown', name: 'unknown' }],
          status: 'WAITING',
          startTime: Date.now(),
          lastActivity: Date.now(),
          firstSafeClickDone: false // Important : on le met à false au début
        };

        // On pré-génère quand même une grille (qui changera peut-être au 1er clic)
        generateRandomMines(game);

        games[id] = game;
        send(ws, { type: 'response', reqId, payload: id });

      } else if (type === 'join') {
        const gameId = msg.gameId;
        const game = games[gameId];
        if (game) {
          if (!game.players.find(p => p.id === msg.player.id)) game.players.push(msg.player);
          subscribers[gameId] = subscribers[gameId] || new Set();
          subscribers[gameId].add(ws);
          send(ws, { type: 'response', reqId, payload: 'true' });
          broadcast(gameId, { type: 'update', gameId, game });
        } else {
          send(ws, { type: 'response', reqId, payload: 'false' });
        }

      } else if (type === 'get') {
        send(ws, { type: 'response', reqId, payload: games[msg.gameId] || null });

      } else if (type === 'subscribe') {
        const gameId = msg.gameId;
        subscribers[gameId] = subscribers[gameId] || new Set();
        subscribers[gameId].add(ws);
        send(ws, { type: 'update', gameId, game: games[gameId] || null });

      } else if (type === 'updateCell') {
        const gameId = msg.gameId;
        const inputCell = msg.cell;
        const game = games[gameId];
        
        if (!game) return;

        const key = `${inputCell.row}_${inputCell.col}`;
        const realCell = game.cells[key];

        // GESTION DU DRAPEAU (pas de logique serveur complexe, juste toggle)
        if (inputCell.isFlagged !== undefined && inputCell.isFlagged !== realCell.isFlagged) {
          realCell.isFlagged = inputCell.isFlagged;
        }

        // GESTION DU DEVOILEMENT (REVEAL)
        if (inputCell.isRevealed && !realCell.isRevealed && !realCell.isFlagged) {
          
          // 1. Logique "First Click Safe"
          if (!game.firstSafeClickDone) {
            ensureSafeStart(game, realCell.row, realCell.col);
            // La grille a potentiellement changé, on ré-récupère la cellule
          }

          const updatedCell = game.cells[key]; // Référence fraîche après ensureSafeStart

          // 2. Si on tombe sur une mine après tout ça -> Perdu
          if (updatedCell.isMine) {
            updatedCell.isRevealed = true;
            game.status = 'LOST';
            // On révèle toutes les mines pour montrer aux joueurs
            Object.values(game.cells).forEach(c => { if(c.isMine) c.isRevealed = true; });
          } else {
            // 3. Sinon, on utilise la récursion serveur pour ouvrir les vides
            revealCellRecursive(game, updatedCell.row, updatedCell.col);
            
            // Vérification de victoire (toutes les non-mines sont révélées ?)
            const allSafeRevealed = Object.values(game.cells)
              .filter(c => !c.isMine)
              .every(c => c.isRevealed);
            
            if (allSafeRevealed) {
              game.status = 'WON';
              game.endTime = Date.now();
            }
          }
        }

        game.lastActivity = Date.now();
        send(ws, { type: 'response', reqId, payload: 'ok' });
        broadcast(gameId, { type: 'update', gameId, game });

      } else if (type === 'list') {
        const arr = Object.values(games).map(g => ({ 
            id: g.id, name: g.name, rows: g.rows, cols: g.cols, status: g.status, playerCount: g.players.length 
        }));
        send(ws, { type: 'response', reqId, payload: arr });
      }
      // ... Autres events (cleanup, unsubscribe...) inchangés ou à garder selon tes besoins
    } catch (e) {
      console.error(e);
    }
  });

  ws.on('close', () => {
    Object.keys(subscribers).forEach(k => subscribers[k].delete(ws));
  });
});