// Only for the isolated 26.3 (protocol 777) fixture, without compression.
const net=require('node:net'),fs=require('node:fs'),crypto=require('node:crypto')
const fixture='build/voice-test/'
const sleep=ms=>new Promise(ok=>setTimeout(ok,ms))
function vi(n){const a=[];do{let b=n&127;n>>>=7;a.push(b|(n?128:0))}while(n);return Buffer.from(a)}
function read(buf){let n=0;for(let i=0;i<Math.min(5,buf.length);i++){
  n|=(buf[i]&127)<<(i*7);if(!(buf[i]&128))return [n,i+1]
}}
function str(s){return Buffer.concat([vi(Buffer.byteLength(s)),Buffer.from(s)])}
function command(line){fs.appendFileSync(fixture+'input.txt',line+'\n')}
function player(name){
  if(!fs.readFileSync(fixture+'server.properties','utf8').includes('server-ip=127.0.0.1'))throw Error('loopback only')
  const sock=net.connect(25589,'127.0.0.1')
  const entities=[]
  let phase=0,buf=Buffer.alloc(0),ready=false
  function send(id,...fields){
    const body=Buffer.concat([vi(id),...fields])
    sock.write(Buffer.concat([vi(body.length),body]))
  }
  const link=new Promise((resolve,reject)=>{
    const timer=setTimeout(()=>reject(Error('No /audio link at stage '+phase)),20000)
    sock.on('error',reject)
    sock.on('close',()=>{clearTimeout(timer);reject(Error('Disconnected at stage '+phase))})
    sock.on('connect',()=>{
      const port=Buffer.alloc(2);port.writeUInt16BE(25589)
      send(0,vi(777),str('127.0.0.1'),port,vi(2))
      send(0,str(name),crypto.randomBytes(16))
    })
    sock.on('data',data=>{
      buf=Buffer.concat([buf,data])
      while(buf.length){
        const size=read(buf)
        if(!size||buf.length<size[0]+size[1])break
        const packet=buf.subarray(size[1],size[0]+size[1])
        buf=buf.subarray(size[0]+size[1])
        const [id,n]=read(packet),payload=packet.subarray(n)
        if(phase===0){
          if(id===2){send(3);phase=1}
        }else if(phase===1){
          if(id===15)send(7,vi(0))
          if(id===4)send(4,payload)
          if(id===3){send(3);phase=2}
        }else{
          if(id===1){
            const [entity,k]=read(payload)
            const [,pos]=read(payload.subarray(k+16))
            const offset=k+16+pos
            entities.push({entity,x:payload.readDoubleBE(offset),y:payload.readDoubleBE(offset+8),z:payload.readDoubleBE(offset+16)})
          }
          if(id===45)send(28,payload)
          if(id===106 && payload.readFloatBE(0)<=0)send(12,vi(0))
          if(id===84)send(44)
          if(id===11)send(11,Buffer.from([65,32,0,0]))
          if(id===73){
            const [teleport,pos]=read(payload)
            send(0,vi(teleport),payload.subarray(pos,pos+24),payload.subarray(pos+48,pos+56))
            if(!ready){
              ready=true;send(44)
              setTimeout(()=>{if(!sock.destroyed)send(7,str('audio'))},500)
            }
          }
          if(id===124){
            const match=payload.toString('latin1').match(/(?:http:\/\/127\.0\.0\.1:18787|https:\/\/voice\.example\.test)\/#[A-Za-z0-9_-]{43}/)
            if(match){clearTimeout(timer);resolve(match[0])}
          }
        }
      }
    })
  })
  function placeAbove(x,y,z,sequence=1){
    const hit=Buffer.alloc(22)
    hit.writeBigUInt64BE((BigInt(x&0x3ffffff)<<38n)|(BigInt(z&0x3ffffff)<<12n)|BigInt(y&0xfff))
    hit[8]=1
    hit.writeFloatBE(.5,9);hit.writeFloatBE(1,13);hit.writeFloatBE(.5,17)
    send(66,vi(0),hit,Buffer.from([0]),vi(sequence))
  }
  function interactAt(x,y,z){
    const target=entities.findLast(p=>Math.hypot(p.x-x,p.y-y,p.z-z)<.5)
    if(!target)throw new Error('Seat not received by client')
    send(26,vi(target.entity),vi(0),Buffer.from([0,0])) // main hand, zero offset, not sneaking
  }
  return {link,placeAbove,interactAt,quit:()=>sock.destroy()}
}
module.exports={sleep,player,command}
if(require.main===module){
  const p=player('ForestOne')
  p.link.then(()=>console.log('PASS Paper /audio link received')).catch(e=>{console.error(e.message);process.exitCode=1}).finally(p.quit)
}
