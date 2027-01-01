import subprocess as sp, re, time, xml.etree.ElementTree as ET
O='/tmp/out'; n=[0]
def sh(*a,t=60):
    try: return sp.run(['adb','shell',*a],capture_output=True,text=True,timeout=t).stdout
    except Exception: return ''
def shot(x):
    n[0]+=1
    with open(f'{O}/{n[0]:02d}-{x}.png','wb') as f: f.write(sp.run(['adb','exec-out','screencap','-p'],capture_output=True,timeout=60).stdout)
def nodes():
    for _ in range(4):
        sh('uiautomator','dump','/sdcard/u.xml'); x=sh('cat','/sdcard/u.xml')
        try: return list(ET.fromstring(x[x.index('<'):]).iter('node'))
        except Exception: time.sleep(1)
    return []
def box(e): return list(map(int,re.findall(r'-?\d+',e.get('bounds'))))
def find(txt,mulai=False,ke=0):
    r=[]
    for e in nodes():
        for k in ('text','content-desc'):
            v=e.get(k,'').strip().lower()
            if v==txt.lower() or mulai and v.startswith(txt.lower()): r.append(e); break
    return r[ke] if len(r)>ke or ke<0 and r else None
def tap(txt,wait=1.2,tries=3,mulai=False,ke=0):
    for _ in range(tries):
        e=find(txt,mulai,ke)
        if e is not None:
            a,b,c,d=box(e); sh('input','tap',str((a+c)//2),str((b+d)//2)); time.sleep(wait); print('ketuk',txt,flush=True); return True
        time.sleep(1)
    print('TIDAK ADA',txt,[e.get('text') or e.get('content-desc') for e in nodes() if e.get('text') or e.get('content-desc')][:60],flush=True); shot('tidak-ada-'+re.sub(r'\W','',txt)); return False
def gulir(d=700): sh('input','swipe','540','2000','540',str(2000-d),'400'); time.sleep(.8)
def putar(r): sh('settings','put','system','accelerometer_rotation','0'); sh('settings','put','system','user_rotation',str(r)); time.sleep(4)
P='com.wartamimi.opgdesigner'
putar(0)
sh('am','start','-n',P+'/.MainActivity'); time.sleep(7); shot('beranda')
pid=sh('pidof',P).strip(); print('pid',pid,flush=True)
tap('3D'); shot('beranda-3d'); tap('Judul')
tap('Buat baru',2); shot('editor-kosong')
tap('Tambah',1.5); shot('tambah')
tap('Kotak',1.5); shot('kotak-isi')
tap('Tambah'); tap('Teks',1.5); shot('teks-isi')
e=find('Teks',ke=-1)
k=[x for x in nodes() if 'EditText' in x.get('class','')]
if k:
    a,b,c,d=box(k[0]); sh('input','tap',str(c-20),str(d-20)); time.sleep(2); shot('keyboard'); sh('input','text','%s2027'); time.sleep(1); shot('ketik'); sh('input','keyevent','4'); time.sleep(1.5)
gulir(); shot('teks-gulir'); gulir(900); shot('teks-gulir2')
tap('Gaya'); shot('gaya'); tap('Warna teks',mulai=True); shot('warna'); tap('#FFC21A') ; shot('warna-pilih'); tap('Selesai')
tap('Posisi'); shot('posisi')
tap('3D'); shot('solid')
s=find('Miring kiri-kanan',ke=-1)
if s is not None:
    a,b,c,d=box(s); sh('input','swipe',str((a+c)//2),str((b+d)//2),str((a+c)//2-200),str((b+d)//2),'400'); time.sleep(1)
s=find('Ketebalan',ke=-1)
if s is not None:
    a,b,c,d=box(s); sh('input','swipe',str(a+30),str((b+d)//2),str(a+400),str((b+d)//2),'400'); time.sleep(1)
shot('solid-2')
tap('Lapisan'); shot('lapisan')
tap('Grafis'); shot('grafis'); tap('Berputar 3D'); gulir(1100); shot('grafis-2')
tap('Lapisan'); tap('Tambah'); tap('Dari template',1.5); shot('dari-template'); tap('Tutup')
tap('Pratinjau',.35); shot('pratinjau-masuk'); time.sleep(1); shot('pratinjau'); putar(1); shot('pratinjau-datar'); putar(0); tap('Tutup')
putar(1); shot('editor-datar'); putar(0)
tap('Ekspor',1.5); shot('ekspor'); tap('Simpan .opg',4); shot('simpan'); tap('SAVE',3) or tap('Save',3); shot('tersimpan')
tap('Kembali',2); shot('beranda-isi')
# template -> ekspor
tap('Nama',1.5); tap('Nama miring',2); shot('template')
tap('Ekspor',1.5); tap('Simpan .opg',4); tap('SAVE',3) or tap('Save',3)
tap('Kembali',2)
# buka contoh
tap('Buka .opg',4); shot('buka'); tap('contoh-grafis.opg',4) ; shot('contoh')
tap('Kembali',2); tap('Menu Nama miring',mulai=True); shot('menu'); sh('input','keyevent','4')
print('pid akhir',sh('pidof',P).strip(),'SAMA' if sh('pidof',P).strip()==pid else 'BERUBAH',flush=True)
# mati oleh sistem lalu dibuka lagi
tap('Nama miring',2); sh('input','keyevent','3'); time.sleep(2); sh('am','kill',P); time.sleep(1); sh('am','start','-n',P+'/.MainActivity'); time.sleep(5); shot('dibuka-lagi')
print(sh('ls','-la','/sdcard/Download'),flush=True)
# ---------------- OPhoneLive
Q='com.yuklive.app'
putar(0); sh('am','start','-n',Q+'/.MainActivity'); time.sleep(14)
for _ in range(3):
    if find('Wait') is not None: tap('Wait',6)
shot('opl-beranda'); tap('Studio',8) or tap('Buka Studio',8)
for nama in ('Nama miring.opg','Grafis 1.opg'):
    tap('Tambah input',3); tap('TEMPLATE',2) or tap('Template',2); shot('opl-template'); tap('IMPOR .OPG',4) or tap('Impor .opg',4); shot('opl-pilih'); tap(nama,5); shot('opl-hasil')
sh('input','keyevent','4')
