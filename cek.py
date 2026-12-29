import socket,ssl,time,struct,subprocess
def greet(host,port,tls):
    t=time.time()
    try:
        s=socket.create_connection((host,port),8)
        if tls: s=ssl.create_default_context().wrap_socket(s,server_hostname=host)
        s.settimeout(8); s.sendall(b'\x03'+bytes(1536)); n=b''
        while len(n)<1537:
            d=s.recv(1537-len(n))
            if not d: return 'putus %d'%len(n)
            n+=d
        return 'OK v%d %d ms'%(n[0],(time.time()-t)*1000)
    except Exception as e: return 'GAGAL '+repr(e)[:90]
for h in ['a.rtmp.youtube.com','b.rtmp.youtube.com','x.rtmp.youtube.com','a.rtmps.youtube.com','b.rtmps.youtube.com']:
    for p,tls in [(1935,0),(80,0),(443,0),(443,1)]:
        print(h,p,'tls' if tls else 'biasa',greet(h,p,tls),flush=True)
for u in ['rtmps://a.rtmps.youtube.com:443/live2/','rtmp://a.rtmp.youtube.com/live2/','rtmp://a.rtmp.youtube.com:80/live2/','rtmp://a.rtmp.youtube.com:443/live2/']:
    t=time.time()
    r=subprocess.run(['timeout','30','ffmpeg','-hide_banner','-loglevel','verbose','-re','-f','lavfi','-i','testsrc=s=640x360:r=30','-f','lavfi','-i','anullsrc','-t','20','-c:v','libx264','-preset','ultrafast','-g','60','-b:v','800k','-pix_fmt','yuv420p','-c:a','aac','-f','flv',u+'zzzz-zzzz-zzzz-zzzz-zzzz'],capture_output=True,text=True)
    print('==',u,'%.1f dtk kode %d'%(time.time()-t,r.returncode)); print('\n'.join([l for l in r.stderr.splitlines() if any(k in l.lower() for k in ('rtmp','tls','error','fail','broken','reset','muxing'))][-12:]),flush=True)
