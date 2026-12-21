const $=id=>document.getElementById(id)
const show=(id,visible)=>{$(id).hidden=!visible}
const say=(id,msg)=>{$(id).textContent=msg}
const error=msg=>say('error',msg)
const action=(id,label,fn,stop=false,disabled=false)=>{
  const b=$(id)
  b.textContent=label
  b.classList.toggle('stop',stop)
  b.disabled=disabled
  b.onclick=fn
}
let ticket=location.hash.slice(1)
history.replaceState(null,'','/')
let ws,ctx,state,capture,source,stream,heartbeat,deadline,waiting=false,epoch=0
const channels=new Map()
const send=message=>{if(ws?.readyState===WebSocket.OPEN)ws.send(message)}
const cmd=msg=>()=>{error('');send(msg)}
function flush(id) {
  const channel=channels.get(id)
  if(!channel)return
  for(const node of channel.nodes)node.stop()
  channels.delete(id)
}
function play(data){
  if(!state||state.deaf||data.byteLength!==644||ctx.state!=='running')return
  const id=new DataView(data).getUint32(0)
  if(!state.sources.includes(id))return
  if(!channels.has(id))channels.set(id,{next:0,nodes:new Set()})
  const c=channels.get(id)
  if(c.next>ctx.currentTime+.12)return
  const samples=new Int16Array(data,4)
  const audio=ctx.createBuffer(1,samples.length,16000)
  const values=audio.getChannelData(0)
  for(let i=0;i<samples.length;i++)values[i]=samples[i]/32768
  const node=ctx.createBufferSource()
  node.buffer=audio
  node.connect(ctx.destination)
  c.nodes.add(node)
  node.onended=()=>{c.nodes.delete(node);node.disconnect()}
  const at=c.next>=ctx.currentTime?c.next:ctx.currentTime+.035
  node.start(at)
  c.next=at+.02
}
function cut(notify=true){
  epoch++
  waiting=false
  if(capture){capture.port.onmessage=null;capture.disconnect();capture.port.close()}
  source?.disconnect()
  stream?.getTracks().forEach(t=>t.stop())
  stream=source=capture=null
  if(notify)send('micOff')
}
async function enable(){
  error('')
  const current=++epoch
  waiting=true
  render()
  try{
    await ctx.resume()
    const media=await navigator.mediaDevices.getUserMedia({audio:{channelCount:1,echoCancellation:true,noiseSuppression:true},video:false})
    if(current!==epoch||!state){media.getTracks().forEach(t=>t.stop());return}
    stream=media
    const track=media.getAudioTracks()[0]
    track.onended=track.onmute=()=>{if(epoch===current)cut()}
    source=ctx.createMediaStreamSource(media)
    capture=new AudioWorkletNode(ctx,'voice-capture',{numberOfInputs:1,numberOfOutputs:0,channelCount:1,channelCountMode:'explicit'})
    capture.port.onmessage=e=>{
      if(epoch===current&&state?.mic&&!track.muted&&track.readyState==='live'&&ws.bufferedAmount<3200)send(e.data)
    }
    source.connect(capture)
    send('micOn')
  }catch{
    if(epoch===current){cut();render();error('마이크 권한과 입력 장치를 확인해 주세요.')}
  }finally{
    if(epoch===current){waiting=false;render()}
  }
}
function render(){
  if(!state)return
  const s=state, me=s.me.id
  const listening=!!s.listeningTo, live=s.speaker?.id===me
  const free=!s.deaf&&!s.partner&&!s.invite&&!listening&&!live
  const canInvite=(s.roles&4)&&free
  document.title=(s.listener?'● '+s.listener.name+' 님에게 전달 중':listening?'● '+s.listeningTo.name+' 님 청취 중':live?'● 전체 방송':s.mic?'● 마이크 켜짐':'마이크 꺼짐')+' · 음성 채팅'
  show('account',true)
  say('who',s.me.name)
  say('mode',s.deaf?'모두 음소거':s.partner?s.partner.name+' 님과 통화 중':listening?'원거리 청취 중':live?'전체 방송 중':'근거리 대화')
  say('range',s.deaf?'마이크와 듣기가 모두 꺼져 있습니다.':s.partner?'두 사람만 연결됨':listening?s.listeningTo.name+' 님 · 내 마이크 꺼짐':live?'모든 차원에 송신 중':'같은 차원 · 반경 '+s.radius+'블록')
  say('micState',waiting?'권한 요청 중':s.mic?'켜짐':'꺼짐')
  say('earsState',s.deaf?'꺼짐':'켜짐')
  $('micState').classList.toggle('on',s.mic)
  $('earsState').classList.toggle('on',!s.deaf)
  action('mic',waiting?'권한 요청 취소':s.mic?'마이크 끄기':'마이크 켜기',s.mic||waiting?()=>{cut();render()}:enable,s.mic,s.deaf||listening)
  $('mic').classList.toggle('primary',!s.mic&&!waiting)
  action('ears',s.deaf?'다시 듣기':'모두 음소거',()=>{
    if(!s.deaf){cut();for(const id of channels.keys())flush(id)}
    send(s.deaf?'hear':'deaf')
  },false)
  const admin=!!(s.roles&1), targets=s.targets||[]
  say('watch',s.listener?s.listener.name+' 님에게 내 음성 전달 중':
    listening?s.listeningTo.name+' 님 청취 중':admin?'청취 중지됨':
    s.consent?'허용됨 · 청취 중인 관리자 없음':'허용 안 함')
  for(const id of ['watch','listenPanel'])$(id).classList.toggle('live',!!s.listener||listening)
  say('explain',s.listener?'동의를 철회하면 원거리 전달이 즉시 중단됩니다.':
    s.partner?'1:1 통화 중에는 원거리 청취가 차단됩니다.':
    listening?'다른 이름을 누르면 청취 대상이 바뀝니다.':
    admin&&!free?'근거리 대화로 돌아오면 청취할 수 있습니다.':
    admin&&targets.length?'이름을 누르면 내 마이크가 꺼지고 선택한 사람의 목소리가 들립니다.':
    admin?'동의하고 마이크를 켠 참가자가 없습니다.':
    s.consent?'마이크를 켠 동안 관리자가 추가 승인 없이 들을 수 있습니다.':
    '허용하면 이번 접속 동안 관리자가 거리와 관계없이 추가 승인 없이 들을 수 있습니다.')
  show('consent',!admin||s.consent)
  action('consent',s.consent?'동의 철회':'이번 접속 동안 허용',cmd(s.consent?'revoke':'allow'),s.consent)
  show('listen',listening)
  action('listen','청취 중지',cmd('stopListen'),true)
  show('targets',admin&&targets.length&&(free||listening))
  $('targets').replaceChildren(...targets.map(p=>{
    const b=document.createElement('button')
    b.textContent=p.name
    b.disabled=p.id===s.listeningTo?.id
    b.setAttribute('aria-pressed',String(b.disabled))
    b.onclick=cmd('listen:'+p.id)
    return b
  }))
  say('onair',live?'내 음성 방송 중':s.speaker?s.speaker.name+' 님 방송 중':'방송 없음')
  $('onair').classList.toggle('live',live)
  $('broadcastPanel').classList.toggle('live',live)
  say('broadcastHint',live?'방송을 종료하면 마이크가 꺼집니다.':
    s.partner?'1:1 통화 중에는 방송이 들리지 않습니다.':
    s.deaf?'음소거 중에는 방송이 들리지 않습니다.':
    listening?'방송하려면 청취를 중지하고 마이크를 켜세요.':
    (s.roles&2)&&!s.mic&&!s.speaker?'방송하려면 마이크를 먼저 켜세요.':
    '음소거와 1:1 통화 중에는 방송이 들리지 않습니다.')
  show('broadcast',s.roles&2)
  action('broadcast',live?'방송 종료':'전체 방송 시작',cmd(live?'stopBroadcast':'broadcast'),live,!live&&(!free||!s.mic||!!s.speaker))
  const i=s.invite
  show('phone',!!i||!!s.partner)
  show('noPhone',!i&&!s.partner&&!canInvite)
  say('noPhone',s.deaf?'다시 듣기를 켜면 초대를 받을 수 있습니다.':listening?'청취를 중지하면 통화할 수 있습니다.':live?'방송을 종료하면 통화할 수 있습니다.':'받은 통화 초대가 없습니다.')
  if(i||s.partner){
    const incoming=i?.to.id===me
    say('caller',s.partner?s.partner.name+' 님과 통화 중':incoming?i.from.name+' 님의 통화 초대':i.to.name+' 님에게 초대를 보냈습니다.')
    say('callHint',s.partner?'통화를 끝내면 마이크가 꺼집니다.':'초대는 30초간 유효합니다. 연결 후 마이크를 직접 켜세요.')
    show('accept',incoming)
    if(incoming)action('accept','수락',cmd('accept:'+i.key))
    action('cancel',s.partner?'통화 종료':incoming?'거절':'초대 취소',cmd(s.partner?'hangup':'cancel:'+i.key),true)
  }
  show('contacts',canInvite)
  if(s.peers){
    $('peers').replaceChildren(...s.peers.map(p=>{
      const b=document.createElement('button')
      b.textContent=p.name+' 초대'
      b.onclick=cmd('invite:'+p.id)
      return b
    }))
    if(!s.peers.length)say('peers','초대 가능한 참가자가 없습니다.')
  }
}
function leave(){
  document.title='연결 종료 · 음성 채팅'
  show('account',false)
  clearInterval(heartbeat)
  clearTimeout(deadline)
  cut(false)
  state=null
  for(const id of channels.keys())flush(id)
  if(ws){ws.onclose=ws.onmessage=null;ws.close()}
  if(ctx&&ctx.state!=='closed')ctx.close()
  show('room',false);show('welcome',true);show('connect',false)
  $('optIn').checked=false
  show('permission',false)
  say('hint','연결이 종료되었습니다. 게임에서 /audio로 새 링크를 열어 주세요.')
}
function resetTimer(){
  clearTimeout(deadline)
  deadline=setTimeout(leave,12000)
}
async function connect(){
  const consent=$('optIn').checked
  $('optIn').disabled=true
  $('connect').disabled=true
  say('connect','연결 중…')
  try{
    ctx=new AudioContext({latencyHint:'interactive'})
    await ctx.resume()
    await ctx.audioWorklet.addModule('/audio.js')
    ws=new WebSocket((location.protocol==='https:'?'wss://':'ws://')+location.host+'/ws')
    ws.binaryType='arraybuffer'
    resetTimer()
    ws.onopen=()=>{
      send(ticket);ticket=''
      if(consent)send('allow')
      heartbeat=setInterval(()=>send('ping'),4000)
    }
    ws.onclose=leave
    ws.onmessage=({data})=>{
      resetTimer()
      if(typeof data!=='string'){play(data);return}
      const next=JSON.parse(data)
      if(next.pong)return
      if(next.denied){if(!state?.mic&&stream)cut();render();error('요청할 권한이 없거나 상대 상태가 바뀌었습니다.');return}
      if((state?.mic&&!next.mic)||state?.partner?.id!==next.partner?.id||next.deaf||next.listeningTo)cut(false)
      state=next
      for(const id of channels.keys())if(!state.sources.includes(id))flush(id)
      show('room',true);show('welcome',false)
      render()
    }
  }catch{leave();error('브라우저의 음성 지원과 HTTPS 연결을 확인해 주세요.')}
}
$('exit').onclick=leave
window.addEventListener('pagehide',leave)
window.addEventListener('hashchange',()=>{
  if(location.hash)location.reload()
})
if(ticket&&window.isSecureContext){
  $('optIn').checked=false
  show('permission',true)
  say('hint','입장하면 같은 차원에서 50블록 이내의 대화가 들립니다.')
  show('connect',true)
  $('connect').onclick=connect
}
