# Holds a pipe's lock (a splice into a full unix socket) while its shadow in proot lives, and asks proot for work.
# Before patch 0009 proot waited for that lock and all of Linux stood still; now the worst mkdir takes some ms.
# The unix line must say "splice alive True" and "probe waited ещё ждёт", or the lock was not held and it proves nothing.
import array, ctypes, fcntl, os, socket, threading, time
libc = ctypes.CDLL(None, use_errno=True)
libc.splice.argtypes=[ctypes.c_int,ctypes.c_void_p,ctypes.c_int,ctypes.c_void_p,ctypes.c_size_t,ctypes.c_uint]; libc.splice.restype=ctypes.c_ssize_t
def run(kind):
    if kind=="unix": a,b=socket.socketpair()
    else:
        l=socket.socket(); l.bind(("127.0.0.1",0)); l.listen(); a=socket.create_connection(l.getsockname()); b,_=l.accept()
    a.setblocking(False); n=0
    # tcp makes room again for a while after it says it's full, megabytes of it: a byte at a time took minutes there.
    for size in (4096,)*5+(64,1):
        try:
            for _ in range(20000): n+=a.send(b"x"*size)
        except BlockingIOError: pass
        time.sleep(0.1)
    r0,w0=os.pipe(); m=0
    while True:
        os.write(w0,b"y"*4096); x=libc.splice(r0,None,a.fileno(),None,4096,2)
        if x<=0: break
        m+=x
        if m>50_000_000: break
    n=(n,m); a.setblocking(True); r,w=os.pipe(); os.write(w,b"y"*30000); res=[]; tid=[]
    def sp(): tid.append(threading.get_native_id()); x=libc.splice(r,None,a.fileno(),None,30000,0); res.append((x,ctypes.get_errno()))
    t=threading.Thread(target=sp,daemon=True); t.start(); time.sleep(0.2)
    wc=open(f"/proc/self/task/{tid[0]}/wchan").read() if t.is_alive() else "-"
    took=[]
    def probe(): s=time.monotonic(); fcntl.ioctl(r,0x541B,array.array("i",[0])); took.append(time.monotonic()-s)
    q=threading.Thread(target=probe,daemon=True); q.start()
    worst=0; s0=time.monotonic(); i=0
    while time.monotonic()-s0<1.5:
        s=time.monotonic(); os.mkdir(f"/tmp/sp{i}"); os.rmdir(f"/tmp/sp{i}"); worst=max(worst,time.monotonic()-s); i+=1; time.sleep(0.01)
    print(kind,"filled",n,"splice alive",t.is_alive(),"res",res,"wchan",wc,"probe waited",took or "ещё ждёт","worst mkdir ms",round(worst*1000,1),"n",i,flush=True)
    b.settimeout(2)
    try:
        while t.is_alive() or q.is_alive(): b.recv(1<<20)
    except TimeoutError: pass
for k in ("unix","tcp"): run(k)
