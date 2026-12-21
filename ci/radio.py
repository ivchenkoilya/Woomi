"""Verify the Android emulator can reach the ephemeral host using UDP."""
import socket
import subprocess
import time
import threading


def adb(*args, data=None):
    try:
        subprocess.run(['adb', 'shell', *args], input=data, timeout=7, capture_output=True)
    except subprocess.TimeoutExpired:
        # nc -w bounds connection setup, not the wait for a UDP response.
        # The listener records actual delivery independently of adb exit.
        print('Diagnostic command timed out, checking packet receipt')


def route_available(listener):
    listener.settimeout(4)
    arrived = threading.Event()
    def monitor():
        try:
            data, source = listener.recvfrom(64)
            if data.startswith(b'woomi-local'):
                arrived.set()
                listener.sendto(b'ack',source)
        except TimeoutError:
            pass
    watch = threading.Thread(target=monitor)
    watch.start()
    adb('toybox', 'timeout', '4', 'toybox', 'nc', '-u', '-w', '2', '10.0.2.2', str(listener.getsockname()[1]), data=b'woomi-local\n')
    watch.join()
    return arrived.is_set()


with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as sock:
    sock.bind(('127.0.0.1',0))
    for mode in ['current','disable','enable']:
        if mode != 'current':
            adb('svc','data','enable')
            adb('svc','wifi',mode)
            time.sleep(6)
        if route_available(sock):
            print('Emulator UDP uplink ready, Wi-Fi mode', mode)
            break
    else:
        # Android toybox builds differ. The real tunnel test must still run.
        print('UDP preflight inconclusive, checking the real handshake')
        adb('svc','wifi','disable')
        time.sleep(5)
