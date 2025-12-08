const WebSocket = require('ws');
const { v4: uuidv4 } = require('uuid');

const wss = new WebSocket.Server({ port: 8080 });
console.log('WebSocket server listening on ws://0.0.0.0:8080');

// In-memory games store: { gameId: { ...gameData... } }
const games = {};
// subscribers: gameId -> Set of ws clients
const subscribers = {};

function send(ws, obj) {
  ws.send(JSON.stringify(obj));
}

function broadcast(gameId, obj) {
  const subs = subscribers[gameId];
  if (!subs) return;
  subs.forEach(ws => {
    if (ws.readyState === WebSocket.OPEN) {
      send(ws, obj);
    }
  });
}

wss.on('connection', function connection(ws) {
  ws.on('message', function incoming(message) {
    try {
      const msg = JSON.parse(message);
      const type = msg.type;
      const reqId = msg.reqId;

      if (type === 'create') {
        const id = uuidv4();
        const name = msg.name || 'Partie';
        const rows = msg.rows || 10;
        const cols = msg.cols || 10;
        const totalMines = msg.totalMines || 10;
        const creator = msg.creator || { id: 'unknown', name: 'unknown' };
        const cells = {};
        // init empty cells map
        for (let r = 0; r < rows; r++) {
          for (let c = 0; c < cols; c++) {
            cells[`${r}_${c}`] = { row: r, col: c, isMine: false, isRevealed: false, isFlagged: false, adjacentMines: 0 };
          }
        }
        const game = {
          id,
          name,
          rows,
          cols,
          totalMines,
          cells,
          players: [creator],
          status: 'WAITING',
          startTime: 0,
          endTime: 0,
          createdAt: Date.now(),
          lastActivity: Date.now(),
          firstSafeClickDone: false
        };
        games[id] = game;
        send(ws, { type: 'response', reqId, payload: id });
      } else if (type === 'join') {
        const gameId = msg.gameId;
        const player = msg.player;
        const game = games[gameId];
        if (!game) {
          send(ws, { type: 'response', reqId, payload: 'false' });
        } else {
          if (!game.players.find(p => p.id === player.id)) game.players.push(player);
          game.lastActivity = Date.now();
          send(ws, { type: 'response', reqId, payload: 'true' });
          broadcast(gameId, { type: 'update', gameId, game });
        }
      } else if (type === 'get') {
        const gameId = msg.gameId;
        const game = games[gameId];
        send(ws, { type: 'response', reqId, payload: game || null });
      } else if (type === 'subscribe') {
        const gameId = msg.gameId;
        subscribers[gameId] = subscribers[gameId] || new Set();
        subscribers[gameId].add(ws);
        // send initial state
        send(ws, { type: 'update', gameId, game: games[gameId] || null });
      } else if (type === 'unsubscribe') {
        const gameId = msg.gameId;
        subscribers[gameId] && subscribers[gameId].delete(ws);
      } else if (type === 'updateGame') {
        const gameObj = msg.game;
        if (!gameObj || !gameObj.id) { send(ws, { type: 'response', reqId, payload: 'ok' }); return; }
        games[gameObj.id] = gameObj;
        games[gameObj.id].lastActivity = Date.now();
        send(ws, { type: 'response', reqId, payload: 'ok' });
        broadcast(gameObj.id, { type: 'update', gameId: gameObj.id, game: games[gameObj.id] });
      } else if (type === 'updateCell') {
        const gameId = msg.gameId;
        const cell = msg.cell;
        const game = games[gameId];
        if (!game) { send(ws, { type: 'response', reqId, payload: 'nok' }); return; }
        const key = `${cell.row}_${cell.col}`;
        game.cells[key] = cell;
        game.lastActivity = Date.now();
        send(ws, { type: 'response', reqId, payload: 'ok' });
        // Broadcast the updated full game state so clients stay in sync
        broadcast(gameId, { type: 'update', gameId, game });
      } else if (type === 'updateCells') {
        const gameId = msg.gameId;
        const cellsObj = msg.cells || {};
        const game = games[gameId];
        if (!game) { send(ws, { type: 'response', reqId, payload: 'nok' }); return; }
        // cellsObj expected as map key->cell
        Object.keys(cellsObj).forEach(k => {
          game.cells[k] = cellsObj[k];
        });
        game.lastActivity = Date.now();
        send(ws, { type: 'response', reqId, payload: 'ok' });
        // Broadcast once after applying all updates
        broadcast(gameId, { type: 'update', gameId, game });
      } else if (type === 'list') {
        const arr = Object.values(games).map(g => ({ id: g.id, name: g.name, rows: g.rows, cols: g.cols, status: g.status }));
        send(ws, { type: 'response', reqId, payload: arr });
      } else if (type === 'cleanup') {
        const oneMonth = Date.now() - (30 * 24 * 60 * 60 * 1000);
        Object.keys(games).forEach(k => { if (games[k].lastActivity < oneMonth) delete games[k]; });
        send(ws, { type: 'response', reqId, payload: 'ok' });
      } else {
        send(ws, { type: 'response', reqId, payload: null });
      }
    } catch (e) {
      console.error('msg parse err', e);
    }
  });

  ws.on('close', () => {
    // remove ws from all subscriber sets
    Object.keys(subscribers).forEach(k => subscribers[k].delete(ws));
  });
});
