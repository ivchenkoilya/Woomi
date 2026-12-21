import socket
with socket.create_server(("10.77.66.1",37911)) as s:
    s.settimeout(300)
    while True:
        c,addr=s.accept()
        with c:
            c.settimeout(3)
            if addr[0]=="10.77.66.2" and c.makefile("rb").readline(20)==b"WOOMI\n":
                c.sendall(b"echo WOOMI\n")
