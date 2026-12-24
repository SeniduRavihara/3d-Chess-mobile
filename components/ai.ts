import { applyMove, Board, Castle, inCheck, Kind, legalMoves, Move, opposite, positionKey, Side } from './chess';

export type Level = 'Easy' | 'Medium' | 'Hard';
const SETTINGS: Record<Level, { depth: number; ms: number; noise: number }> = {
  Easy: { depth: 1, ms: 300, noise: 120 },
  Medium: { depth: 3, ms: 1200, noise: 15 },
  Hard: { depth: 8, ms: 3000, noise: 0 },
};

// The search runs on a flat array: 1..6 = P N B R Q K, negative for Black. That is much faster than Board objects.
const KINDS: Kind[] = ['P', 'N', 'B', 'R', 'Q', 'K'];
const VALUE = [0, 100, 320, 330, 500, 900, 20000];
const KNIGHT = [[-2, -1], [-2, 1], [-1, -2], [-1, 2], [1, -2], [1, 2], [2, -1], [2, 1]];
const RAYS = [[-1, 0], [1, 0], [0, -1], [0, 1], [-1, -1], [-1, 1], [1, -1], [1, 1]];
const MATE = 100000, INF = 1000000;
const TIMEOUT = {};

const flat = (board: Board) => board.flat().map(p => (p ? (KINDS.indexOf(p.kind) + 1) * (p.side === 'w' ? 1 : -1) : 0));

function placement(kind: number, sq: number, white: boolean, endgame: boolean) {
  const row = white ? sq >> 3 : 7 - (sq >> 3), col = sq & 7; // row 7 is the piece's own back rank
  const centre = 3.5 - Math.max(Math.abs(row - 3.5), Math.abs(col - 3.5)); // 0 at the edge, 3 in the middle
  switch (kind) {
    case 1: return (6 - row) * (endgame ? 12 : 4) + (col > 1 && col < 6 ? centre * 8 : 0);
    case 2: return centre * 15 - 25;
    case 3: return centre * 8 - (row === 7 ? 12 : 0);
    case 4: return row === 1 ? 12 : col === 3 || col === 4 ? 5 : 0;
    case 5: return centre * 3;
    default: return endgame ? centre * 15 : row === 7 ? (col < 3 || col > 5 ? 25 : 0) : -20 * (7 - row);
  }
}

function evaluate(b: number[], sign: number) {
  let score = 0, heavy = 0;
  for (let i = 0; i < 64; i++) { const k = Math.abs(b[i]); if (k > 1 && k < 6) heavy += VALUE[k]; }
  for (let i = 0; i < 64; i++) {
    const p = b[i];
    if (p) { const k = Math.abs(p), v = VALUE[k] + placement(k, i, p > 0, heavy < 2600); score += p > 0 ? v : -v; }
  }
  return score * sign;
}

/** Encoded as from | to << 6. Castling and en passant are only considered at the root, through legalMoves. */
function generate(b: number[], sign: number, capturesOnly: boolean) {
  const out: number[] = [];
  const step = (from: number, r: number, c: number) => {
    if (r < 0 || r > 7 || c < 0 || c > 7) return false;
    const target = b[r * 8 + c] * sign;
    if (target < 0 || (!target && !capturesOnly)) out.push(from | ((r * 8 + c) << 6));
    return target === 0;
  };
  for (let from = 0; from < 64; from++) {
    const p = b[from] * sign;
    if (p <= 0) continue;
    const row = from >> 3, col = from & 7;
    if (p === 1) {
      const next = row - sign;
      if (next < 0 || next > 7) continue;
      if (!b[next * 8 + col] && (!capturesOnly || next === 0 || next === 7)) {
        out.push(from | ((next * 8 + col) << 6));
        const two = (next - sign) * 8 + col;
        if (!capturesOnly && row === (sign > 0 ? 6 : 1) && !b[two]) out.push(from | (two << 6));
      }
      for (const dc of [-1, 1]) if (col + dc >= 0 && col + dc < 8 && b[next * 8 + col + dc] * sign < 0) out.push(from | ((next * 8 + col + dc) << 6));
    } else if (p === 2) for (const [dr, dc] of KNIGHT) step(from, row + dr, col + dc);
    else if (p === 6) for (const [dr, dc] of RAYS) step(from, row + dr, col + dc);
    else for (let i = p === 3 ? 4 : 0; i < (p === 4 ? 4 : 8); i++) {
      let r = row + RAYS[i][0], c = col + RAYS[i][1];
      while (step(from, r, c)) { r += RAYS[i][0]; c += RAYS[i][1]; }
    }
  }
  const order = (m: number) => { const victim = Math.abs(b[m >> 6]); return victim ? victim * 10 - Math.abs(b[m & 63]) : 0; };
  return out.sort((x, y) => order(y) - order(x));
}

const attacked = (b: number[], sign: number) => {
  const king = b.indexOf(6 * sign);
  return king < 0 || generate(b, -sign, true).some(m => m >> 6 === king);
};

function search(b: number[], sign: number, depth: number, alpha: number, beta: number, ply: number, deadline: number): number {
  if (Date.now() > deadline) throw TIMEOUT;
  const quiet = depth <= 0;
  let best = -INF;
  if (quiet) {
    best = evaluate(b, sign);
    if (best >= beta) return best;
    if (best > alpha) alpha = best;
  }
  for (const m of generate(b, sign, quiet)) {
    const from = m & 63, to = m >> 6, piece = b[from], captured = b[to];
    if (Math.abs(captured) === 6) return MATE - ply; // the previous move left its king hanging
    b[from] = 0;
    b[to] = Math.abs(piece) === 1 && (to < 8 || to > 55) ? 5 * sign : piece;
    let score: number;
    try { score = -search(b, -sign, depth - 1, -beta, -alpha, ply + 1, deadline); }
    finally { b[from] = piece; b[to] = captured; }
    if (score > best) best = score;
    if (score > alpha) alpha = score;
    if (alpha >= beta) break;
  }
  // Every reply loses the king: checkmate if attacked now, otherwise stalemate.
  if (!quiet && (best === -INF || best <= -(MATE - ply - 2)) && !attacked(b, sign)) {
    const stuck = generate(b, sign, false).every(m => {
      const next = b.slice(); next[m >> 6] = next[m & 63]; next[m & 63] = 0;
      return attacked(next, sign);
    });
    if (stuck) return 0;
  }
  return best === -INF ? 0 : best;
}

/** Yields between root moves so the interface stays responsive; resolves null when cancelled. */
export async function chooseMove(
  board: Board, side: Side, castle: Castle, ep: [number, number] | null, level: Level, pastKeys: string[], cancelled: () => boolean,
): Promise<Move | null> {
  const { depth: maxDepth, ms, noise } = SETTINGS[level];
  const sign = side === 'w' ? 1 : -1, deadline = Date.now() + ms;
  let moves = legalMoves(board, side, castle, ep).map(move => {
    const next = applyMove(board, move);
    const givesStalemate = !inCheck(next, opposite(side)) && legalMoves(next, opposite(side), castle, null).length === 0;
    const key = positionKey(next, opposite(side), castle, null);
    return { move, b: flat(next), bonus: Math.random() * noise, drawn: givesStalemate || pastKeys.filter(k => k === key).length >= 2, score: 0 };
  }).sort(() => Math.random() - 0.5);
  if (moves.length < 2) return moves[0]?.move ?? null;
  let best = moves[0].move;
  try {
    for (let depth = 1; depth <= maxDepth; depth++) {
      let alpha = -INF;
      for (const m of moves) {
        await new Promise(resolve => setTimeout(resolve, 0));
        if (cancelled()) return null;
        m.score = (m.drawn ? 0 : -search(m.b, -sign, depth - 1, -INF, -(alpha - m.bonus), 1, deadline)) + m.bonus;
        if (m.score > alpha) alpha = m.score;
      }
      moves = [...moves].sort((x, y) => y.score - x.score);
      best = moves[0].move;
      if (alpha > MATE - 100) break;
    }
  } catch (error) {
    if (error !== TIMEOUT) throw error; // out of time: keep the last fully searched depth
  }
  return best;
}
