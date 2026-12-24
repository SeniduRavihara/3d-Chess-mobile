export type Side = 'w' | 'b';
export type Kind = 'K' | 'Q' | 'R' | 'B' | 'N' | 'P';
export type Piece = { side: Side; kind: Kind } | null;
export type Board = Piece[][];
export type Castle = { wK: boolean; wQ: boolean; bK: boolean; bQ: boolean };
export type Move = { from: [number, number]; to: [number, number]; promotion?: Kind; enPassant?: boolean; castle?: 'K' | 'Q' };

export const pieceGlyph: Record<Side, Record<Kind, string>> = {
  w: { K: '♔', Q: '♕', R: '♖', B: '♗', N: '♘', P: '♙' },
  b: { K: '♚', Q: '♛', R: '♜', B: '♝', N: '♞', P: '♟' },
};
export const opposite = (side: Side): Side => side === 'w' ? 'b' : 'w';
export function initialBoard(): Board {
  return [
    ['R','N','B','Q','K','B','N','R'].map(kind => ({ side: 'b' as Side, kind: kind as Kind })),
    Array.from({ length: 8 }, () => ({ side: 'b' as Side, kind: 'P' as Kind })),
    ...Array.from({ length: 4 }, () => Array.from({ length: 8 }, () => null)),
    Array.from({ length: 8 }, () => ({ side: 'w' as Side, kind: 'P' as Kind })),
    ['R','N','B','Q','K','B','N','R'].map(kind => ({ side: 'w' as Side, kind: kind as Kind })),
  ];
}
const inside = (r: number, c: number) => r >= 0 && r < 8 && c >= 0 && c < 8;

export function attacked(board: Board, row: number, col: number, by: Side): boolean {
  const pawnRow = row + (by === 'w' ? 1 : -1);
  for (const dc of [-1, 1]) if (inside(pawnRow, col + dc) && board[pawnRow][col + dc]?.side === by && board[pawnRow][col + dc]?.kind === 'P') return true;
  for (const [dr, dc] of [[-2,-1],[-2,1],[-1,-2],[-1,2],[1,-2],[1,2],[2,-1],[2,1]]) {
    const p = inside(row + dr, col + dc) ? board[row + dr][col + dc] : null;
    if (p?.side === by && p.kind === 'N') return true;
  }
  for (const [dr, dc] of [[-1,-1],[-1,0],[-1,1],[0,-1],[0,1],[1,-1],[1,0],[1,1]]) {
    let r = row + dr, c = col + dc, distance = 1;
    while (inside(r, c)) {
      const p = board[r][c];
      if (p) {
        if (p.side === by && (p.kind === 'K' && distance === 1 || p.kind === 'Q' || (dr === 0 || dc === 0) && p.kind === 'R' || dr !== 0 && dc !== 0 && p.kind === 'B')) return true;
        break;
      }
      r += dr; c += dc; distance++;
    }
  }
  return false;
}
export function inCheck(board: Board, side: Side): boolean {
  for (let r = 0; r < 8; r++) for (let c = 0; c < 8; c++) if (board[r][c]?.side === side && board[r][c]?.kind === 'K') return attacked(board, r, c, opposite(side));
  return true;
}
const PROMOTIONS: Kind[] = ['Q','R','B','N'];
function pseudo(board: Board, side: Side, castle: { wK: boolean; wQ: boolean; bK: boolean; bQ: boolean }, ep: [number,number] | null): Move[] {
  const result: Move[] = [], add = (from: [number,number], r: number, c: number, extra: Partial<Move> = {}) => { if (inside(r,c) && board[r][c]?.side !== side) for (const promotion of extra.promotion ? PROMOTIONS : [undefined]) result.push({ from, to: [r,c], ...extra, ...(promotion ? { promotion } : {}) }); };
  for (let r=0;r<8;r++) for (let c=0;c<8;c++) {
    const p=board[r][c]; if (!p || p.side!==side) continue;
    const from: [number,number]=[r,c];
    if (p.kind==='P') {
      const dir=side==='w'?-1:1, start=side==='w'?6:1, last=side==='w'?0:7;
      if (inside(r+dir,c) && !board[r+dir][c]) { add(from,r+dir,c,r+dir===last?{promotion:'Q'}:{}); if(r===start&&!board[r+2*dir][c])add(from,r+2*dir,c); }
      for(const dc of [-1,1]) { const nr=r+dir,nc=c+dc; if(inside(nr,nc)&&(board[nr][nc]?.side===opposite(side)||ep?.[0]===nr&&ep?.[1]===nc)) add(from,nr,nc,{...(nr===last?{promotion:'Q'}:{}),...(ep?.[0]===nr&&ep?.[1]===nc?{enPassant:true}:{})}); }
    } else if(p.kind==='N') for(const [dr,dc] of [[-2,-1],[-2,1],[-1,-2],[-1,2],[1,-2],[1,2],[2,-1],[2,1]])add(from,r+dr,c+dc);
    else if(p.kind==='K') {
      for(let dr=-1;dr<=1;dr++)for(let dc=-1;dc<=1;dc++)if(dr||dc)add(from,r+dr,c+dc);
      const home=side==='w'?7:0, rights=side==='w'?['wK','wQ']:['bK','bQ'];
      if(r===home&&c===4&&!inCheck(board,side)) {
        if(castle[rights[0] as keyof typeof castle]&&!board[home][5]&&!board[home][6]&&board[home][7]?.kind==='R'&&!attacked(board,home,5,opposite(side))&&!attacked(board,home,6,opposite(side))) result.push({from,to:[home,6],castle:'K'});
        if(castle[rights[1] as keyof typeof castle]&&!board[home][1]&&!board[home][2]&&!board[home][3]&&board[home][0]?.kind==='R'&&!attacked(board,home,3,opposite(side))&&!attacked(board,home,2,opposite(side))) result.push({from,to:[home,2],castle:'Q'});
      }
    } else {
      const dirs=p.kind==='B'?[[-1,-1],[-1,1],[1,-1],[1,1]]:p.kind==='R'?[[-1,0],[1,0],[0,-1],[0,1]]:[[-1,-1],[-1,0],[-1,1],[0,-1],[0,1],[1,-1],[1,0],[1,1]];
      for(const [dr,dc] of dirs) { let nr=r+dr,nc=c+dc; while(inside(nr,nc)){if(board[nr][nc]){add(from,nr,nc);break;}add(from,nr,nc);nr+=dr;nc+=dc;} }
    }
  }
  return result;
}
export function applyMove(board: Board, move: Move): Board {
  const next=board.map(row=>row.slice()),[fr,fc]=move.from,[tr,tc]=move.to,piece=next[fr][fc];
  next[tr][tc]=piece?{...piece, ...(move.promotion?{kind:move.promotion}:{})}:null; next[fr][fc]=null;
  if(move.enPassant)next[fr][tc]=null;
  if(move.castle){next[tr][move.castle==='K'?5:3]=next[tr][move.castle==='K'?7:0];next[tr][move.castle==='K'?7:0]=null;}
  return next;
}
export function legalMoves(board: Board, side: Side, castle: { wK: boolean; wQ: boolean; bK: boolean; bQ: boolean }, ep: [number,number] | null): Move[] {
  return pseudo(board,side,castle,ep).filter(move=>!inCheck(applyMove(board,move),side));
}
export function squareName([r,c]: [number,number]) { return `${'abcdefgh'[c]}${8-r}`; }
export function moveLabel(board: Board, move: Move) { const p=board[move.from[0]][move.from[1]]; return `${p?.kind==='P'?'':p?.kind ?? ''}${squareName(move.from)}${board[move.to[0]][move.to[1]]||move.enPassant?'×':'–'}${squareName(move.to)}${move.promotion?`=${move.promotion}`:''}`; }
/** What counts as "the same position" for threefold repetition. En passant only matters when a pawn can really take. */
export function positionKey(board: Board, side: Side, castle: Castle, ep: [number,number] | null) {
  const canTake=!!ep&&[-1,1].some(dc=>{const p=board[ep[0]+(side==='w'?1:-1)][ep[1]+dc];return p?.side===side&&p.kind==='P';});
  return board.map(row=>row.map(p=>p?p.side+p.kind:'-').join('')).join('/')+side+[castle.wK,castle.wQ,castle.bK,castle.bQ].map(Number).join('')+(canTake?ep:'');
}
/** Bare kings, a single minor piece, or only bishops on one square colour. */
export function insufficientMaterial(board: Board) {
  const bishops=new Set<number>();let knights=0,bishopCount=0;
  for(let r=0;r<8;r++)for(let c=0;c<8;c++){const kind=board[r][c]?.kind;if(!kind||kind==='K')continue;if(kind==='N')knights++;else if(kind==='B'){bishopCount++;bishops.add((r+c)%2);}else return false;}
  return knights+bishopCount<=1||(!knights&&bishops.size<2);
}
