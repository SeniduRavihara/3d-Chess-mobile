import { Canvas, useThree } from '@react-three/fiber/native';
import type { PerspectiveCamera } from 'three';
import useControls from './useControls';
import React, { Suspense, useEffect, useMemo, useRef, useState } from 'react';
import { Modal, ScrollView, StatusBar, StyleSheet, Text, TouchableOpacity, View, useWindowDimensions } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import Model from './Model';
import { chooseMove, Level } from './ai';
import { cameraDistance, pickSquares } from './boardGeometry';
import { applyMove, Board, inCheck, initialBoard, insufficientMaterial, legalMoves, Move, moveLabel, opposite, pieceGlyph, positionKey, Side } from './chess';

const reach = (camera: PerspectiveCamera, flipped: boolean, aspect: number) => {
  const d = cameraDistance(aspect), pitch = 0.95;
  camera.position.set((flipped ? 1 : -1) * d * Math.cos(pitch), d * Math.sin(pitch), 0);
  camera.lookAt(0, 0, 0);
};

/** Shares the camera with the touch handler and places it behind the chosen side. */
function CameraRig({ cameraRef, flipped }: { cameraRef: React.RefObject<PerspectiveCamera | null>; flipped: boolean }) {
  const camera = useThree(state => state.camera) as PerspectiveCamera;
  const aspect = useThree(state => state.size.width / Math.max(1, state.size.height));
  useEffect(() => { cameraRef.current = camera; reach(camera, flipped, aspect); }, [camera, cameraRef, flipped, aspect]);
  return null;
}

type SceneProps = React.ComponentProps<typeof Model> & { flipped: boolean; onTap: (squares: [number, number][]) => void };
function Chess3DScene({ flipped, onTap, ...model }: SceneProps) {
  const [OrbitControls, events] = useControls();
  const camera = useRef<PerspectiveCamera | null>(null), size = useRef({ width: 1, height: 1 });
  const touch = useRef({ x: 0, y: 0, pageX: 0, pageY: 0, time: 0, tap: false });
  return <View style={s.modelWrap} {...events}
    onLayout={event => { size.current = event.nativeEvent.layout; events.onLayout(event); }}
    onResponderGrant={({ nativeEvent: e }) => { touch.current = { x: e.locationX, y: e.locationY, pageX: e.pageX, pageY: e.pageY, time: Date.now(), tap: e.touches.length < 2 }; }}
    onResponderMove={event => {
      const e = event.nativeEvent, t = touch.current;
      if (e.touches.length > 1 || Math.hypot(e.pageX - t.pageX, e.pageY - t.pageY) > 10) t.tap = false;
      events.onResponderMove(event);
    }}
    onResponderRelease={() => {
      events.onResponderRelease();
      const t = touch.current;
      if (!t.tap || Date.now() - t.time > 500 || !camera.current) return;
      onTap(pickSquares(t.x / size.current.width * 2 - 1, 1 - t.y / size.current.height * 2, camera.current, model.board));
    }}>
    <View style={StyleSheet.absoluteFill} pointerEvents="none">
      <Canvas events={null as any} gl={{ alpha: false }} camera={{ position: [-7, 10, 0], fov: 40 }} style={{ backgroundColor: BG }}>
        <color attach="background" args={[BG]} /><ambientLight intensity={1.6} /><directionalLight position={[-4, 9, 5]} intensity={3} />
        <CameraRig cameraRef={camera} flipped={flipped} />
        <OrbitControls enablePan={false} minZoom={6} maxZoom={40} minPolarAngle={0.07} maxPolarAngle={1.35} />
        <Suspense fallback={null}><Model {...model} /></Suspense>
      </Canvas>
    </View>
  </View>;
}

const BG = '#101a19', PANEL = '#1b2926', CREAM = '#e9dfca', GREEN = '#76966d', GOLD = '#d5b77b';
const initialCastle = () => ({ wK: true, wQ: true, bK: true, bQ: true });
type Snapshot = { board: Board; turn: Side; castle: ReturnType<typeof initialCastle>; ep: [number,number] | null; halfmove: number; fullmove: number; selected: [number,number] | null; targets: Move[]; last: Move | null; history: string[]; captures: { w: number; b: number }; };
const SIDES: { label: string; human: Side | null }[] = [{ label: 'White', human: 'w' }, { label: 'Black', human: 'b' }, { label: '2 players', human: null }];
const LEVELS: Level[] = ['Easy', 'Medium', 'Hard'];

export default function Model3DScreen() {
  const [board,setBoard]=useState<Board>(initialBoard),[turn,setTurn]=useState<Side>('w');
  const [castle,setCastle]=useState(initialCastle),[ep,setEp]=useState<[number,number]|null>(null),[halfmove,setHalfmove]=useState(0),[fullmove,setFullmove]=useState(1);
  const [selected,setSelected]=useState<[number,number]|null>(null),[targets,setTargets]=useState<Move[]>([]),[last,setLast]=useState<Move|null>(null),[history,setHistory]=useState<string[]>([]),[undoStack,setUndoStack]=useState<Snapshot[]>([]);
  const [captures,setCaptures]=useState({w:0,b:0});
  const [flipped,setFlipped]=useState(false),[show3d,setShow3d]=useState(false);
  const [human,setHuman]=useState<Side|null>('w'),[level,setLevel]=useState<Level>('Medium'),[choosing,setChoosing]=useState(false),[promotion,setPromotion]=useState<Move[]>([]);
  const {width}=useWindowDimensions(); const size=Math.min(width-32,470), tile=size/8;
  const legal=useMemo(()=>legalMoves(board,turn,castle,ep),[board,turn,castle,ep]);
  const checked=inCheck(board,turn), finished=legal.length===0, result=finished?(checked?`${turn==='w'?'White':'Black'} is checkmated`:'Draw by stalemate'):checked?`${turn==='w'?'White':'Black'} is in check`:`${turn==='w'?'White':'Black'} to move`;
  const pastKeys=useMemo(()=>[...undoStack,{board,turn,castle,ep}].map(p=>positionKey(p.board,p.turn,p.castle,p.ep)),[undoStack,board,turn,castle,ep]);
  const draw=finished?null:insufficientMaterial(board)?'Draw by insufficient material':halfmove>=100?'Draw by the fifty-move rule':pastKeys.filter(k=>k===pastKeys[pastKeys.length-1]).length>=3?'Draw by repetition':null;
  const gameOver=finished||!!draw, computerTurn=!gameOver&&human!==null&&turn!==human;
  const checkedKing=useMemo<[number,number]|null>(()=>{if(checked)for(let r=0;r<8;r++)for(let c=0;c<8;c++)if(board[r][c]?.kind==='K'&&board[r][c]?.side===turn)return[r,c];return null;},[board,turn,checked]);
  const saveSnapshot=()=>setUndoStack(stack=>[...stack,{board,turn,castle,ep,halfmove,fullmove,selected,targets,last,history,captures}]);
  const reset=()=>{setBoard(initialBoard());setTurn('w');setCastle(initialCastle());setEp(null);setHalfmove(0);setFullmove(1);setSelected(null);setTargets([]);setLast(null);setHistory([]);setCaptures({w:0,b:0});setUndoStack([]);setPromotion([]);};
  const startGame=(side:Side|null)=>{reset();setHuman(side);setFlipped(side==='b');setChoosing(false);};
  const undo=()=>{
    // Against the computer, go back to the person's own turn.
    let index=undoStack.length-1;if(human!==null)while(index>0&&undoStack[index].turn!==human)index--;
    const snap=undoStack[index];if(!snap)return;setPromotion([]);setBoard(snap.board);setTurn(snap.turn);setCastle(snap.castle);setEp(snap.ep);setHalfmove(snap.halfmove);setFullmove(snap.fullmove);setSelected(null);setTargets([]);setLast(snap.last);setHistory(snap.history);setCaptures(snap.captures);setUndoStack(s=>s.slice(0,index));};
  const movePiece=(move:Move)=>{
    if(gameOver)return;saveSnapshot();const moving=board[move.from[0]][move.from[1]], captured=move.enPassant?board[move.from[0]][move.to[1]]:board[move.to[0]][move.to[1]];
    if(captured){const value:Record<string,number>={P:1,N:3,B:3,R:5,Q:9,K:0};setCaptures(current=>({...current,[turn]:current[turn]+value[captured.kind]}));}
    setBoard(applyMove(board,move));
    const nextCastle={...castle};if(moving?.kind==='K'){if(turn==='w'){nextCastle.wK=false;nextCastle.wQ=false;}else{nextCastle.bK=false;nextCastle.bQ=false;}}
    if(moving?.kind==='R'){if(move.from[0]===7&&move.from[1]===0)nextCastle.wQ=false;if(move.from[0]===7&&move.from[1]===7)nextCastle.wK=false;if(move.from[0]===0&&move.from[1]===0)nextCastle.bQ=false;if(move.from[0]===0&&move.from[1]===7)nextCastle.bK=false;}
    if(captured?.kind==='R'){if(move.to[0]===7&&move.to[1]===0)nextCastle.wQ=false;if(move.to[0]===7&&move.to[1]===7)nextCastle.wK=false;if(move.to[0]===0&&move.to[1]===0)nextCastle.bQ=false;if(move.to[0]===0&&move.to[1]===7)nextCastle.bK=false;}
    setCastle(nextCastle);setEp(moving?.kind==='P'&&Math.abs(move.to[0]-move.from[0])===2?[(move.to[0]+move.from[0])/2,move.to[1]]:null);
    setHalfmove(moving?.kind==='P'||captured?0:halfmove+1);if(turn==='b')setFullmove(fullmove+1);
    setHistory(h=>[...h,moveLabel(board,move)]);setTurn(opposite(turn));setSelected(null);setTargets([]);setLast(move);setPromotion([]);
  };
  const playRef=useRef(movePiece);playRef.current=movePiece;
  useEffect(()=>{
    if(!computerTurn)return;let cancelled=false;
    const timer=setTimeout(()=>{chooseMove(board,turn,castle,ep,level,pastKeys,()=>cancelled).then(move=>{if(move&&!cancelled)playRef.current(move);});},400);
    return()=>{cancelled=true;clearTimeout(timer);};
  },[computerTurn,board,turn,castle,ep,level,pastKeys]);
  // Squares are the possible meanings of a tap, best guess first: in 3D a tall piece can cover the square behind it.
  const tapSquares=(squares:[number,number][])=>{
    if(gameOver||computerTurn)return;
    for(const [r,c] of squares){const options=targets.filter(m=>m.to[0]===r&&m.to[1]===c);if(options.length>1){setPromotion(options);return;}if(options.length){movePiece(options[0]);return;}}
    const from=squares.find(([r,c])=>board[r][c]?.side===turn);
    if(from&&!(selected?.[0]===from[0]&&selected?.[1]===from[1])){const [r,c]=from;setSelected(from);setTargets(legal.filter(m=>m.from[0]===r&&m.from[1]===c));}
    else {setSelected(null);setTargets([]);}
  };
  const rows=Array.from({length:8},(_,i)=>flipped?7-i:i), cols=Array.from({length:8},(_,i)=>flipped?7-i:i);
  const statusText=draw??(computerTurn?'Computer is thinking…':result);
  const playerName=(side:Side)=>human===null?`Player ${side==='w'?1:2}`:side===human?'You':`Computer · ${level}`;
  return <SafeAreaView style={s.safe}><StatusBar barStyle="light-content" backgroundColor={BG}/>{show3d?<View style={s.scenePage}>
    <View style={s.sceneHeader}><TouchableOpacity onPress={()=>setShow3d(false)} style={s.back}><Text style={s.backText}>‹  Back to game</Text></TouchableOpacity><Text style={s.sceneTitle}>{statusText}</Text><Text style={s.sceneHint}>Tap to move · drag to orbit · pinch to zoom</Text></View>
    <Chess3DScene board={board} last={last} selected={selected} targets={targets} check={checkedKing} flipped={flipped} onTap={tapSquares} />
    <TouchableOpacity style={s.sceneButton} onPress={()=>setShow3d(false)}><Text style={s.sceneButtonText}>Return to the game</Text></TouchableOpacity>
  </View>:<ScrollView style={s.page} contentContainerStyle={s.content} showsVerticalScrollIndicator={false}>
    <View style={s.header}><View><Text style={s.eyebrow}>THE QUIET BATTLE</Text><Text style={s.title}>Chess, in focus.</Text></View><TouchableOpacity style={s.viewButton} onPress={()=>setShow3d(true)}><Text style={s.viewIcon}>◈</Text><Text style={s.viewLabel}>3D VIEW</Text></TouchableOpacity></View>
    <View style={s.player}><View style={[s.avatar,s.blackAvatar]}><Text style={s.avatarPiece}>♚</Text></View><View style={s.playerInfo}><Text style={s.playerName}>BLACK</Text><Text style={s.playerSub}>{playerName('b')}</Text></View><View style={s.captured}><Text style={s.capturedText}>{captures.b>0?`+${captures.b}`:''}</Text></View><Text style={s.clock}>∞</Text></View>
    <View style={[s.statusBar,checked&&s.checkBar]}><View style={[s.turnDot,turn==='w'?s.whiteDot:s.darkDot]}/><Text style={s.statusText}>{statusText}</Text><Text style={s.moveNo}>{String(fullmove).padStart(2,'0')}</Text></View>
    <View style={[s.board,{width:size,height:size}]}>{rows.map((r,ri)=><View key={r} style={s.row}>{cols.map((c,ci)=>{const p=board[r][c], light=(r+c)%2===1, isSelected=selected?.[0]===r&&selected?.[1]===c, target=targets.find(m=>m.to[0]===r&&m.to[1]===c), previous=last&&(last.from[0]===r&&last.from[1]===c||last.to[0]===r&&last.to[1]===c), kingCheck=checked&&p?.side===turn&&p.kind==='K';
      return <TouchableOpacity activeOpacity={0.82} onPress={()=>tapSquares([[r,c]])} key={c} style={[s.square,{width:tile,height:tile},light?s.lightSquare:s.darkSquare,previous&&s.lastSquare,isSelected&&s.selectedSquare,kingCheck&&s.kingCheck]}>
        {ci===0&&<Text style={[s.coord,s.coordTop,light?s.darkCoord:s.lightCoord]}>{8-r}</Text>}{ri===7&&<Text style={[s.coord,s.coordBottom,light?s.darkCoord:s.lightCoord]}>{'abcdefgh'[c]}</Text>}
        {target&&<View style={p?s.captureRing:s.moveDot}/>}{p&&<Text style={[s.piece,{fontSize:tile*.74},p.side==='w'?s.whitePiece:s.blackPiece]}>{pieceGlyph[p.side][p.kind]}</Text>}
      </TouchableOpacity>;
    })}</View>)}</View>
    <View style={s.player}><View style={[s.avatar,s.whiteAvatar]}><Text style={s.avatarPiece}>♔</Text></View><View style={s.playerInfo}><Text style={s.playerName}>WHITE</Text><Text style={s.playerSub}>{playerName('w')}</Text></View><View style={s.captured}><Text style={s.capturedText}>{captures.w>0?`+${captures.w}`:''}</Text></View><Text style={[s.clock,s.activeClock]}>{turn==='w'&&!gameOver?'●':'∞'}</Text></View>
    <View style={s.actions}><TouchableOpacity style={s.action} onPress={undo} disabled={!undoStack.length}><Text style={[s.actionIcon,!undoStack.length&&s.disabled]}>↶</Text><Text style={[s.actionText,!undoStack.length&&s.disabled]}>UNDO</Text></TouchableOpacity><TouchableOpacity style={s.action} onPress={()=>setFlipped(!flipped)}><Text style={s.actionIcon}>↕</Text><Text style={s.actionText}>FLIP</Text></TouchableOpacity><TouchableOpacity style={s.action} onPress={()=>setChoosing(true)}><Text style={s.actionIcon}>⟳</Text><Text style={s.actionText}>NEW GAME</Text></TouchableOpacity></View>
    <View style={s.movesHeader}><Text style={s.movesTitle}>MOVE HISTORY</Text><Text style={s.movesCount}>{history.length} {history.length===1?'MOVE':'MOVES'}</Text></View>
    {history.length===0?<View style={s.emptyMoves}><Text style={s.emptyIcon}>♟</Text><Text style={s.emptyText}>Your game starts with the first move.</Text></View>:<View style={s.moveList}>{Array.from({length:Math.ceil(history.length/2)},(_,i)=><View key={i} style={[s.moveRow,i===Math.ceil(history.length/2)-1&&s.currentMoveRow]}><Text style={s.moveIndex}>{String(i+1).padStart(2,'0')}</Text><Text style={s.moveItem}>{history[i*2]}</Text><Text style={s.moveItem}>{history[i*2+1]||'···'}</Text></View>)}</View>}
    <Text style={s.footer}>3D MODEL “CHESS BOARD” BY ANTHONY YANEZ  ·  CC BY 4.0</Text>
  </ScrollView>}
    <Modal transparent visible={choosing} animationType="fade" onRequestClose={()=>setChoosing(false)}><View style={s.shade}><View style={s.dialog}>
      <Text style={s.dialogTitle}>New game</Text><Text style={s.sceneHint}>Computer level</Text>
      <View style={s.choices}>{LEVELS.map(l=><TouchableOpacity key={l} style={[s.choice,l===level&&s.chosen]} onPress={()=>setLevel(l)}><Text style={s.choiceText}>{l}</Text></TouchableOpacity>)}</View>
      <Text style={s.sceneHint}>Start as</Text>
      <View style={s.choices}>{SIDES.map(o=><TouchableOpacity key={o.label} style={s.choice} onPress={()=>startGame(o.human)}><Text style={s.choiceText}>{o.label}</Text></TouchableOpacity>)}</View>
      <TouchableOpacity style={s.back} onPress={()=>setChoosing(false)}><Text style={s.backText}>Cancel</Text></TouchableOpacity>
    </View></View></Modal>
    <Modal transparent visible={promotion.length>0} animationType="fade" onRequestClose={()=>setPromotion([])}><View style={s.shade}><View style={s.dialog}>
      <Text style={s.dialogTitle}>Promote pawn to</Text>
      <View style={s.choices}>{promotion.map(m=><TouchableOpacity key={m.promotion} style={s.choice} onPress={()=>movePiece(m)}><Text style={s.promoteGlyph}>{pieceGlyph[turn][m.promotion!]}</Text></TouchableOpacity>)}</View>
    </View></View></Modal>
  </SafeAreaView>;
}

const s=StyleSheet.create({shade:{flex:1,backgroundColor:'rgba(0,0,0,.6)',alignItems:'center',justifyContent:'center',padding:24},dialog:{width:'100%',maxWidth:380,backgroundColor:PANEL,borderRadius:16,padding:20},dialogTitle:{color:'#f6f1e8',fontSize:20,fontWeight:'700',marginBottom:8},choices:{flexDirection:'row',gap:8,marginVertical:12},choice:{flex:1,minHeight:48,borderRadius:10,borderWidth:1,borderColor:'#394944',alignItems:'center',justifyContent:'center'},chosen:{backgroundColor:GREEN},choiceText:{color:CREAM,fontSize:14,fontWeight:'700'},promoteGlyph:{color:CREAM,fontSize:38},safe:{flex:1,backgroundColor:BG},page:{flex:1,backgroundColor:BG},content:{alignItems:'center',paddingHorizontal:16,paddingBottom:32},header:{width:'100%',flexDirection:'row',alignItems:'center',justifyContent:'space-between',paddingTop:14,paddingBottom:18},eyebrow:{color:GOLD,fontSize:10,fontWeight:'800',letterSpacing:2},title:{color:'#f6f1e8',fontSize:25,fontWeight:'700',letterSpacing:-.5,marginTop:3},viewButton:{borderColor:'#394944',borderWidth:1,borderRadius:12,paddingHorizontal:12,paddingVertical:8,alignItems:'center',flexDirection:'row',gap:7},viewIcon:{color:GOLD,fontSize:17},viewLabel:{color:'#e6e0d5',fontSize:10,fontWeight:'800',letterSpacing:1},player:{width:'100%',height:54,flexDirection:'row',alignItems:'center',gap:11},avatar:{width:38,height:38,borderRadius:12,alignItems:'center',justifyContent:'center'},blackAvatar:{backgroundColor:'#28312e'},whiteAvatar:{backgroundColor:'#e4dccb'},avatarPiece:{fontSize:27,color:'#f5f0e5',lineHeight:31},playerInfo:{flex:1},playerName:{fontSize:12,color:'#f1ede5',fontWeight:'800',letterSpacing:1.4},playerSub:{fontSize:11,color:'#88938b',marginTop:3},captured:{minWidth:32,alignItems:'flex-end'},capturedText:{color:GOLD,fontSize:13,fontWeight:'700'},clock:{color:'#65716b',fontSize:18,fontWeight:'600',width:27,textAlign:'right'},activeClock:{color:GREEN},statusBar:{width:'100%',height:38,marginTop:3,marginBottom:6,backgroundColor:PANEL,borderRadius:9,paddingHorizontal:12,flexDirection:'row',alignItems:'center',gap:8},checkBar:{backgroundColor:'#4b2825'},turnDot:{width:8,height:8,borderRadius:4},whiteDot:{backgroundColor:'#f3ead7'},darkDot:{backgroundColor:'#748078'},statusText:{color:'#d9ded7',fontSize:12,fontWeight:'600',flex:1},moveNo:{color:'#839088',fontSize:11,fontWeight:'700',letterSpacing:1},board:{overflow:'hidden',borderRadius:4,borderWidth:1,borderColor:'#455249'},row:{flexDirection:'row'},square:{alignItems:'center',justifyContent:'center',position:'relative'},lightSquare:{backgroundColor:'#e7ddc8'},darkSquare:{backgroundColor:'#789071'},lastSquare:{backgroundColor:'#c4b66c'},selectedSquare:{backgroundColor:'#b6a64e'},kingCheck:{backgroundColor:'#bd6558'},coord:{position:'absolute',fontSize:9,fontWeight:'800',zIndex:3},coordTop:{top:2,left:3},coordBottom:{bottom:1,right:3},darkCoord:{color:'#61745a'},lightCoord:{color:'#eee5d1'},piece:{textAlign:'center',textAlignVertical:'center',includeFontPadding:false},whitePiece:{color:'#fffaf0',textShadowColor:'#28312b',textShadowOffset:{width:0,height:1},textShadowRadius:2},blackPiece:{color:'#29342e',textShadowColor:'#d9d2be',textShadowOffset:{width:0,height:1},textShadowRadius:1},moveDot:{position:'absolute',width:'24%',aspectRatio:1,borderRadius:50,backgroundColor:'rgba(30,47,36,.34)'},captureRing:{position:'absolute',width:'90%',height:'90%',borderWidth:4,borderColor:'rgba(35,49,38,.38)',borderRadius:50},actions:{width:'100%',flexDirection:'row',marginTop:14,marginBottom:20,backgroundColor:PANEL,borderRadius:14,paddingVertical:9},action:{flex:1,alignItems:'center',justifyContent:'center',gap:2},actionIcon:{fontSize:21,color:'#e5d8bb'},actionText:{color:'#9da99f',fontSize:9,fontWeight:'800',letterSpacing:1},disabled:{opacity:.35},movesHeader:{width:'100%',flexDirection:'row',justifyContent:'space-between',alignItems:'center',marginBottom:9},movesTitle:{color:'#d7ddd5',fontSize:11,fontWeight:'800',letterSpacing:1.5},movesCount:{color:'#859289',fontSize:10,fontWeight:'700',letterSpacing:1},emptyMoves:{width:'100%',height:61,borderColor:'#2a3934',borderStyle:'dashed',borderWidth:1,borderRadius:11,alignItems:'center',justifyContent:'center',flexDirection:'row',gap:9},emptyIcon:{fontSize:18,color:'#69776d'},emptyText:{fontSize:12,color:'#849087'},moveList:{width:'100%',borderRadius:10,overflow:'hidden',backgroundColor:PANEL},moveRow:{height:38,flexDirection:'row',alignItems:'center',paddingHorizontal:13,borderBottomWidth:1,borderBottomColor:'#2c3934'},currentMoveRow:{backgroundColor:'#26352d'},moveIndex:{color:'#839087',fontSize:11,width:38},moveItem:{color:'#e6dfd2',fontSize:13,fontWeight:'600',width:75},footer:{color:'#67766c',fontSize:9,fontWeight:'700',letterSpacing:1.5,marginTop:22},scenePage:{flex:1,backgroundColor:BG,padding:20,justifyContent:'space-between'},sceneHeader:{paddingTop:12},back:{paddingVertical:12},backText:{color:GOLD,fontSize:14,fontWeight:'700'},sceneTitle:{fontSize:26,color:'#f6f1e8',fontWeight:'700',marginTop:24},sceneHint:{fontSize:13,color:'#929c93',marginTop:6},modelWrap:{flex:1,marginVertical:20},sceneButton:{height:52,borderRadius:14,backgroundColor:GREEN,alignItems:'center',justifyContent:'center'},sceneButtonText:{color:'#fffaf0',fontSize:14,fontWeight:'800'}});
