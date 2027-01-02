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
P='com.yuklive.app'
sh('am','start','-n',P+'/.MainActivity'); time.sleep(12); shot('beranda')
pid=sh('pidof',P).strip(); print('pid',pid,flush=True)
tap('Studio',8) or tap('Open Studio',8); shot('studio')
tap('Add input',3); shot('tambah'); tap('Phone camera',9); shot('kamera')
sh('input','keyevent','4'); time.sleep(2); shot('kamera-2')
tap('Record',7); shot('rekam')
tap('Multiview',4); shot('multiview'); tap('Multiview',3)
for t in ('Scenes','Overlay','Audio','Controls'): tap(t,2); shot('panel-'+t)
e=[x for x in nodes() if re.match(r'\d\d:\d\d:\d\d',x.get('text',''))]
if e:
    a,b,c,d=map(int,re.findall(r'\d+',e[0].get('bounds'))); sh('input','tap',str((a+c)//2),str((b+d)//2)); time.sleep(5)
shot('selesai-rekam')
sh('input','keyevent','4'); time.sleep(3); tap('Settings',3); shot('pengaturan')
for i in range(9): sh('input','swipe','500','1900','500','500','200'); time.sleep(.6)
shot('tentang')
print('pid akhir',sh('pidof',P).strip(),'sama' if sh('pidof',P).strip()==pid else 'BERUBAH',flush=True)
print(sh('dumpsys','meminfo',P)[-0:].split('Objects')[0][-900:],flush=True)
print(sh('ls','-la','/sdcard/Movies/OPhoneLive'),flush=True)
