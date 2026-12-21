"""Loopback-only Paper harness. No production world, contacts or service credentials."""
from pathlib import Path
import subprocess, sys, shutil, hashlib, uuid, time, os
root=Path(__file__).resolve().parents[2]
cwd=root/'build'/'voice-test'
mode=sys.argv[1] if len(sys.argv)>1 else 'survival'
assert mode in ('survival','chase')
paper=Path(os.getenv('TEST_PAPER',root/'server')).resolve()
assert any(line.strip()=='eula=true' for line in (paper/'eula.txt').read_text().splitlines())
cwd.mkdir(exist_ok=True)
assert cwd.resolve().parent==(root/'build').resolve()
p=cwd/'plugins'
p.mkdir(exist_ok=True)
for folder in ('cache','libraries','versions'):
    if not (cwd/folder).exists(): shutil.copytree(paper/folder,cwd/folder)
for f in ('paper.jar','eula.txt'):shutil.copy2(paper/f,cwd/f)
for sub in ('FriendsVoice','TailChase','OpenAudioMc'):(p/sub).mkdir(exist_ok=True)
def offline(name):
    return str(uuid.UUID(bytes=hashlib.md5(('OfflinePlayer:'+name).encode()).digest(),version=3))
admin=offline('ForestOne')
config=(root/'voice/resources/config.yml').read_text(encoding='utf8').replace('8787','18787').replace('[]','['+admin+']')
if '--tls' in sys.argv: config=config.replace('http://127.0.0.1:18787','https://voice.example.test')
(p/'FriendsVoice/config.yml').write_text(config,encoding='utf8')
(p/'OpenAudioMc/config.yml').write_text('options:\n  voicechat-radius: 50\n  voicechat-moderation-support: false\n')
(p/'TailChase/config.yml').write_text('manager: '+admin+'\ncenter-x: 0\ncenter-z: 0\nallow-duo: true\n')
(p/'TailChase/state.yml').write_text('seats: []\nnames:\n'+''.join('  '+offline(n)+': '+label+'\n' for n,label in zip(['ForestOne','ForestTwo','ForestThree','ForestFour'],['소나무','여울','바람','별빛'])),encoding='utf8')
shutil.copy2(root/'dist/FriendsVoice.jar',p/'FriendsVoice.jar')
modeJar='RealNames.jar' if mode=='survival' else 'TailChase.jar'
for old in ('RealNames.jar','TailChase.jar'):
    if (p/old).exists():(p/old).replace(cwd/old)
if '--lobby-test' in sys.argv:
    assert mode=='chase'
    with (p/'TailChase/config.yml').open('a') as cfg:
        cfg.write('lobby-builder: '+admin+'\n')
shutil.copy2(root/'dist'/modeJar,p/modeJar)
assert {f.name for f in p.glob('*.jar')}=={modeJar,'FriendsVoice.jar'}
(cwd/'server.properties').write_text('''server-ip=127.0.0.1
server-port=25589
online-mode=false
enforce-secure-profile=false
enable-rcon=false
enable-query=false
white-list=false
network-compression-threshold=-1
level-name=fixture
level-type=minecraft:flat
generator-settings={"layers":[{"block":"minecraft:bedrock","height":1},{"block":"minecraft:dirt","height":2},{"block":"minecraft:grass_block","height":1}],"biome":"minecraft:plains"}
difficulty=peaceful
spawn-protection=0
view-distance=3
simulation-distance=3
pause-when-empty-seconds=-1
''')
commands=cwd/'input.txt'
commands.write_text('')
with (cwd/'boot.log').open('wb') as log:
    proc=subprocess.Popen(['java','-Xms512M','-Xmx2G','-Dfile.encoding=UTF-8','-Dterminal.jline=false','-Dterminal.ansi=false','-jar','paper.jar','--nogui'],cwd=cwd,stdin=subprocess.PIPE,stdout=log,stderr=subprocess.STDOUT)
    sent=0
    try:
        for _ in range(4500):
            if proc.poll() is not None:break
            lines=commands.read_text(encoding='utf-8-sig').splitlines()
            for line in lines[sent:]:
                proc.stdin.write((line+'\n').encode())
                proc.stdin.flush()
            sent=len(lines)
            if lines and lines[-1]=='stop':break
            time.sleep(.2)
    finally:
        if proc.poll() is None and 'stop' not in commands.read_text().splitlines():
            proc.stdin.write(b'stop\n')
            proc.stdin.flush()
        sys.exit(proc.wait(timeout=120))
