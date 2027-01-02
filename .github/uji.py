import subprocess as sp, re, time, sys, xml.etree.ElementTree as ET
O='/tmp/out'; n=[0]
def sh(*a,t=60):
    try: return sp.run(['adb','shell',*a],capture_output=True,text=True,timeout=t).stdout
    except Exception as e: return ''
def shot(x):
    n[0]+=1
    with open(f'{O}/{n[0]:02d}-{x}.png','wb') as f: f.write(sp.run(['adb','exec-out','screencap','-p'],capture_output=True,timeout=60).stdout)
def nodes():
    for _ in range(4):
        sh('uiautomator','dump','/sdcard/u.xml'); x=sh('cat','/sdcard/u.xml')
        try: return list(ET.fromstring(x[x.index('<'):]).iter('node'))
        except Exception: time.sleep(1)
    return []
def tap(txt,wait=2.0,tries=4):
    for _ in range(tries):
        for e in nodes():
            for k in ('text','content-desc'):
                if e.get(k,'').strip().lower()==txt.lower():
                    a,b,c,d=map(int,re.findall(r'\d+',e.get('bounds'))); sh('input','tap',str((a+c)//2),str((b+d)//2)); time.sleep(wait); print('ketuk',txt,flush=True); return True
        time.sleep(1.5)
    print('TIDAK ADA',txt,[e.get('text') or e.get('content-desc') for e in nodes() if e.get('text') or e.get('content-desc')][:40],flush=True); shot('tidak-ada-'+re.sub(r'\W','',txt)); return False
def teks(nama):
    t=[e.get('text') or e.get('content-desc') for e in nodes() if e.get('text') or e.get('content-desc')]; print('LAYAR',nama,'|',' ~ '.join(t)[:1300],flush=True); return t
P='com.yuklive.app'
def log(k): 
    print(sh('logcat','-d','-s',k)[-3000:],flush=True)
sh('settings','put','system','accelerometer_rotation','0'); sh('settings','put','system','user_rotation','0'); time.sleep(2)
sh('am','broadcast','-a','android.intent.action.MEDIA_SCANNER_SCAN_FILE','-d','file:///sdcard/Download/tembus.png')
sh('am','start','-n',P+'/.MainActivity'); time.sleep(15); pid=sh('pidof',P).strip(); print('pid',pid)
for _ in range(4):
    if any(e.get('text')=='Wait' for e in nodes()): tap('Wait',6)
teks('awal'); shot('beranda'); log('USBLIB')
sh('settings','put','system','user_rotation','1'); time.sleep(4)
tap('Studio',9); tap('Add input',3); teks('tambah'); tap('Phone camera',10); shot('kamera')
tap('Overlay',2); teks('overlay'); tap('Add input',3,2); shot('tambah'); tap('Image / Video',5); teks('pemilih'); shot('pemilih')
if not tap('tembus.png',6,2):
    tap('Show roots',3,1); teks('akar'); tap('Downloads',4,1); tap('tembus.png',6,2)
time.sleep(4); teks('png'); shot('png')
tap('Multiview',5); shot('multiview'); tap('Multiview',3)
tap('Controls',2); tap('Studio Mode',6); shot('studio-mode'); tap('Studio Mode',4)
tap('Record',8); shot('rekam'); teks('rekam')
for t in ('Scenes','Overlay','Audio','Controls'): tap(t,2)
shot('audio'); print('pid akhir',sh('pidof',P).strip(),'sama' if sh('pidof',P).strip()==pid else 'BERUBAH',flush=True)
