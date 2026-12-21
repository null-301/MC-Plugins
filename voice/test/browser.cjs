const {player,command,sleep}=require('./paper.cjs')
const path=require('node:path'),assert=require('node:assert/strict')
const {chromium}=require(process.env.VOICE_PLAYWRIGHT||'playwright')
const bots=[]
let browser,proxy,step='startup'
async function check(label,fn){step=label;await fn();console.log('PASS',label)}
async function layout(page,screen){
  const good=await page.evaluate(()=>{
    const root=document.documentElement
    return root.scrollWidth<=innerWidth&&root.scrollHeight<=innerHeight&&
      [...document.querySelectorAll('button,section,h1,h2,h3,p,.notice')].every(el=>
        !el.offsetWidth || (el.scrollWidth<=el.clientWidth+1&&el.getBoundingClientRect().bottom<=innerHeight))
  })
  assert(good,'Overflow on '+screen)
  if(screen)await page.screenshot({path:'build/voice-test/'+screen+'.png'})
}
async function enter(name,width){
  const bot=player(name)
  bots.push(bot)
  const url=await bot.link
  assert.equal(new URL(url).origin,proxy?'https://voice.example.test':'http://127.0.0.1:18787')
  const context=await browser.newContext({viewport:{width,height:width*9/16}})
  const page=await context.newPage()
  page.setDefaultTimeout(4800)
  await page.addInitScript(()=>{
    window.received=0
    window.voiceErrors=0
    const start=AudioBufferSourceNode.prototype.start
    AudioBufferSourceNode.prototype.start=function(...args){
      if(this.buffer.getChannelData(0).some(sample=>Math.abs(sample)>.0001))window.received++
      return start.apply(this,args)
    }
    const native=window.WebSocket
    window.WebSocket=class extends native{
      constructor(...args){super(...args);window.testSocket=this}
    }
  })
  page.on('pageerror',()=>console.error('Browser runtime error in',step))
  await page.goto(url)
  assert(!await page.isChecked('#optIn'))
  if(name==='ForestTwo')await page.check('#optIn')
  await layout(page,name==='ForestOne'?'entry':'')
  await page.click('#connect')
  await page.waitForSelector('#room')
  assert(!page.url().includes('#'))
  assert.equal(await page.textContent('#mic'),'마이크 켜기')
  assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),true)
  if(name==='ForestOne'){
    const empty=await page.context().newPage()
    await empty.goto(new URL(url).origin)
    assert(!await empty.isVisible('#connect'))
    assert((await empty.textContent('#hint')).includes('/audio'))
    await layout(empty,'')
    const replay=empty
    replay.setDefaultTimeout(5000)
    await replay.goto(url)
    await replay.click('#connect')
    await until(replay,'hint','종료')
    assert(!await replay.isVisible('#room'))
    await replay.close()
  }
  return page
}
const tap=async(p,key)=>p.click('#'+key)
const until=async(p,sel,value)=>p.waitForFunction(([key,val])=>document.getElementById(key).textContent.includes(val),[sel,value])
async function mic(p){
  await tap(p,'mic')
  await until(p,'mic','끄기')
}
async function sound(p,expected){
  await sleep(320)
  const first=await p.evaluate(()=>window.received)
  if(expected)await p.waitForFunction(i=>window.received>=i+3,first,{timeout:3200})
  else {await sleep(400);assert.equal(await p.evaluate(()=>window.received),first)}
}
async function move(x){
  command('tp ForestTwo '+x+' -60 0')
  await sleep(400)
}
async function main(){
  if(process.argv.includes('--tls'))proxy=await require('./tls.cjs')()
  browser=await chromium.launch({executablePath:process.env.VOICE_CHROME||'C:/Program Files/Google/Chrome/Application/chrome.exe',
    headless:true,args:['--use-fake-device-for-media-stream','--use-fake-ui-for-media-stream','--autoplay-policy=no-user-gesture-required',...proxy?.args||[]]})
  step='game command + browser join'
  const a=await enter('ForestOne',1920)
  const b=await enter('ForestTwo',2560)
  const c=await enter('ForestThree',3840)
  await check('Three /audio links, one-use entry, permissions, 1080p/1440p/4K desktop',async()=>{
    await layout(a,'dashboard')
    await layout(b,'participant')
    await layout(c,'')
    assert(await a.evaluate(()=>document.getElementById('callPanel').offsetTop===document.getElementById('broadcastPanel').offsetTop))
    await a.setViewportSize({width:1920,height:920})
    await layout(a,'')
    await a.setViewportSize({width:1920,height:1080})
    assert.equal(await a.textContent('#who'),'소나무')
    assert.equal(await b.textContent('#who'),'여울')
    await until(b,'watch','허용됨')
    assert(!await c.isChecked('#optIn'))
    for(const id of ['listen','targets','broadcast','contacts'])assert(!await b.isVisible('#'+id))
    for(const id of ['broadcast','contacts'])assert(await a.isVisible('#'+id))
    for(const msg of ['listen:2','broadcast','invite:1']){
      await b.evaluate(x=>{document.getElementById('error').textContent='';window.testSocket.send(x)},msg)
      await until(b,'error','권한')
    }
    command('tp ForestOne 0 -60 0')
    command('tp ForestThree 0 -60 4')
    await move(49)
    await sound(a,false)
    await mic(b)
  })
  await check('49 blocks audible',()=>sound(a,true))
  await check('50 blocks audible',async()=>{await move(50);await sound(a,true)})
  await check('51 blocks silent',async()=>{await move(51);await sound(a,false)})
  await check('entry opt-in, target switching, revocation and re-selection',async()=>{
    const select=name=>a.locator('#targets').getByRole('button',{name,exact:true}).click()
    await select('여울')
    await until(b,'watch','소나무')
    await until(b,'watch','전달 중')
    assert(await b.isVisible('#watch'))
    assert((await b.title()).includes('전달 중'))
    assert(await b.evaluate(()=>document.documentElement.scrollWidth<=innerWidth))
    await layout(b,'consent')
    await layout(a,'admin')
    await sound(a,true)
    await mic(c)
    assert.equal(await a.locator('#targets button').count(),1)
    await tap(c,'consent')
    await select('바람')
    await until(c,'watch','전달 중')
    await until(b,'watch','허용됨')
    assert(!(await b.title()).includes('전달 중'))
    await sound(a,true)
    await select('여울')
    await until(c,'watch','허용됨')
    await tap(c,'mic')
    await until(b,'watch','전달 중')
    await tap(a,'listen');await sound(a,false)
    await select('여울');await sound(a,true)
    await tap(b,'mic');await sound(a,false)
    await mic(b);await sound(a,false)
    await select('여울');await sound(a,true)
    await tap(b,'consent')
    await until(b,'watch','허용 안 함')
    await sound(a,false)
    assert(!await a.isVisible('#targets'))
    assert(!await a.isVisible('#listen'))
    await tap(b,'mic')
  })
  await check('whole-room broadcast, deafen, stop',async()=>{
    await move(90)
    await mic(a);await sound(b,false)
    await tap(a,'broadcast')
    await until(b,'onair','소나무')
    await layout(a,'broadcast')
    await sound(b,true);await sound(c,true)
    await tap(b,'ears');await sound(b,false)
    await tap(a,'broadcast')
    await until(a,'mic','켜기')
    await tap(b,'ears');await sound(c,false)
  })
  await check('named 1:1, decline, accept, isolation, end muted',async()=>{
    const invite=a.getByRole('button',{name:'여울 초대'})
    await invite.click();await until(b,'caller','소나무')
    await layout(b,'invitation')
    await tap(b,'cancel');await invite.click();await tap(b,'accept')
    await until(a,'mode','여울');await until(b,'mode','소나무')
    await layout(a,'call')
    await mic(a);await sound(b,true);await sound(c,false)
    await mic(b);await sound(a,true)
    await tap(b,'cancel');await until(a,'mic','켜기')
    await sound(c,false);await sound(b,false)
  })
  await check('game quit disconnects web client',async()=>{
    bots[1].quit()
    await b.waitForSelector('#welcome')
    await until(b,'hint','종료')
  })
  await check('microphone denial keeps session muted',async()=>{
    await c.evaluate(()=>{navigator.mediaDevices.getUserMedia=async()=>{delete navigator.mediaDevices.getUserMedia;throw new DOMException('denied','NotAllowedError')}})
    await tap(c,'mic')
    await until(c,'error','권한')
    await layout(c,'')
    await until(c,'mic','켜기')
    await sound(a,false)
    await mic(c)
    await sound(a,true)
  })
}
main().catch(e=>{
  console.error('FAIL',step,e.name,String(e.message).split('\n')[0].replace(/https?:\S+/g,'[url]'))
  process.exitCode=1
}).finally(async()=>{for(const b of bots)b.quit();await browser?.close();proxy?.server.close()})
