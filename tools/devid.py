M = (1<<64)-1
def rotl(x,b): return ((x<<b)|(x>>(64-b))) & M
def siphash13(k0,k1,data):
    v0=k0^0x736f6d6570736575; v1=k1^0x646f72616e646f6d
    v2=k0^0x6c7967656e657261; v3=k1^0x7465646279746573
    def rnd():
        nonlocal v0,v1,v2,v3
        v0=(v0+v1)&M; v1=rotl(v1,13); v1^=v0; v0=rotl(v0,32)
        v2=(v2+v3)&M; v3=rotl(v3,16); v3^=v2
        v0=(v0+v3)&M; v3=rotl(v3,21); v3^=v0
        v2=(v2+v1)&M; v1=rotl(v1,17); v1^=v2; v2=rotl(v2,32)
    b=len(data)&0xff; n=len(data)//8
    for i in range(n):
        m=int.from_bytes(data[i*8:i*8+8],'little'); v3^=m; rnd(); v0^=m
    last=data[n*8:]
    m=(b<<56)|int.from_bytes(last+b'\x00'*(8-len(last)),'little')
    v3^=m; rnd(); v0^=m
    v2^=0xff
    rnd(); rnd(); rnd()
    return v0^v1^v2^v3

host=b"DESKTOP-CJIPHSP"; user=b"admin"
data = host + b"\xff" + user + b"\xff"
print(format(siphash13(0,0,data), 'x'))
