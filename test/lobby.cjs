// Run only with python voice/test/fixture.py chase --lobby-test.
const {player, command, sleep}=require('../voice/test/paper.cjs')
const fs=require('node:fs')
const bots=[]
const log='build/voice-test/boot.log'
async function expect(condition,label,timeout=5000){
  const start=Date.now(), offset=fs.statSync(log).size
  const marker='LOBBY_TEST_'+label
  while(Date.now()-start<timeout){
    command('execute '+condition+' run say '+marker)
    await sleep(350)
    const sender=label==='guest_sits'?'Cushion':'Server'
    if(fs.readFileSync(log).subarray(offset).toString().includes('['+sender+'] '+marker)){
      console.log('PASS',label)
      return
    }
  }
  throw new Error(label)
}
async function run(){
  const a=player('ForestOne'),b=player('ForestTwo')
  bots.push(a,b)
  await Promise.all(bots.map(bot=>bot.link))
  await expect('if entity @a[name=ForestOne,gamemode=creative] if entity @a[name=ForestTwo,gamemode=adventure]','initial_modes')
  command('fill 0 -61 0 4 -61 4 stone')
  command('kill @e[type=minecraft:cushion]')
  command('fill 1 -60 0 4 -60 4 air')
  command('tp ForestOne 0.5 -60 0.5')
  command('tp ForestTwo 0.5 -60 3.5')
  for(const name of ['ForestOne','ForestTwo'])command('item replace entity '+name+' weapon.mainhand with minecraft:oak_stairs 8')
  await sleep(900)
  a.placeAbove(2,-61,0)
  await expect('if block 2 -60 0 minecraft:oak_stairs','builder_placed_stairs')
  command('gamemode creative ForestTwo')
  await sleep(500)
  b.placeAbove(2,-61,3)
  await sleep(500)
  await expect('if block 2 -60 3 minecraft:air','other_creative_denied')
  for(const name of ['ForestOne','ForestTwo'])command('item replace entity '+name+' weapon.mainhand with minecraft:red_cushion')
  await sleep(450)
  b.placeAbove(2,-61,3,2)
  await sleep(400)
  await expect('unless entity @e[type=minecraft:cushion]','guest_cannot_place_cushion')
  a.placeAbove(2,-61,2,2)
  await expect('if entity @e[type=minecraft:cushion,x=2.5,y=-60,z=2.5,distance=..0.5]','builder_placed_cushion')
  command('gamemode adventure ForestTwo')
  command('clear ForestTwo')
  await sleep(500)
  b.interactAt(2.5,-60,2.5)
  await expect('as ForestTwo on vehicle if entity @s[type=minecraft:cushion]','guest_sits')
  command('tail start')
  await expect('if entity @a[name=ForestOne,gamemode=survival] if entity @a[name=ForestTwo,gamemode=survival]','match_survival',18000)
  await expect('unless items entity ForestOne weapon.mainhand *','empty_hand')
  await expect('at ForestTwo unless entity @e[type=minecraft:cushion,distance=..20]','guest_moved_at_start')
  command('tail stop')
  await expect('if entity @a[name=ForestOne,gamemode=creative] if entity @a[name=ForestTwo,gamemode=adventure]','lobby_restored')
}
run().catch(e=>{console.error('FAIL',e.message);process.exitCode=1}).finally(()=>bots.forEach(b=>b.quit()))
