// Self-signed loopback fixture only. No system trust changes, hosts edits or public listeners.
const fs=require('node:fs'),path=require('node:path'),tls=require('node:tls'),net=require('node:net')
const {execFileSync}=require('node:child_process')
const {createHash,X509Certificate}=require('node:crypto')
module.exports=async function start(){
  const openssl=process.env.VOICE_OPENSSL||'openssl'
  const tmp=fs.mkdtempSync(path.resolve('build/voice-test/tmp-'))
  const host='voice.example.test'
  let cert,key
  try{
    execFileSync(openssl,['req','-x509','-newkey','rsa:2048','-nodes','-days','1','-keyout','local.key','-out','local.crt','-subj','/CN='+host,'-addext','subjectAltName=DNS:'+host],{cwd:tmp,stdio:'ignore'})
    cert=fs.readFileSync(path.join(tmp,'local.crt'))
    key=fs.readFileSync(path.join(tmp,'local.key'))
  }finally{
    for(const f of ['local.key','local.crt'])fs.rmSync(path.join(tmp,f),{force:true})
    fs.rmdirSync(tmp)
  }
  const pin=createHash('sha256').update(new X509Certificate(cert).publicKey.export({type:'spki',format:'der'})).digest('base64')
  const server=tls.createServer({cert,key},s=>{
    if(s.servername!==host)return s.destroy()
    const upstream=net.connect(18787,'127.0.0.1')
    s.on('error',()=>upstream.destroy())
    upstream.on('error',()=>s.destroy())
    s.on('close',()=>upstream.destroy())
    upstream.pipe(s).pipe(upstream)
  })
  await new Promise((ok,fail)=>server.once('error',fail).listen(19443,'127.0.0.1',ok))
  return {server,args:['--no-proxy-server','--host-resolver-rules=MAP '+host+' 127.0.0.1:19443, MAP * ~NOTFOUND, EXCLUDE 127.0.0.1',
    '--ignore-certificate-errors-spki-list='+pin]}
}
