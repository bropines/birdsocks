"""Regression check for the packaged x86_64 daemon. Uses only loopback and temporary state."""
import os
from pathlib import Path
import socket
import subprocess
import tempfile
import time

DAEMON = Path(__file__).resolve().parents[2] / "app/src/main/jniLibs/x86_64/libnetbird.so"
MARKER = "test-only-private-proxy-marker"


def check(directory):
    with socket.socket() as reservation:
        reservation.bind(("127.0.0.1", 0))
        port = reservation.getsockname()[1]
    command = [DAEMON, "-socket", directory / "daemon.sock", "-config", directory / "config.json",
               "-log-file", f"console,{directory}/client.log"]
    env = dict(HOME=str(directory), PATH=os.environ["PATH"], NB_STATE_DIR=str(directory),
               NB_USE_NETSTACK_MODE="true", NB_SOCKS5_LISTENER_PORT=str(port),
               NB_BIRDSOCKS_CONTROL_PROXY=f"http://sample:{MARKER}@wrong host:8080")
    console = directory / "console"
    with console.open("wb") as stream:
        process = subprocess.Popen(command, cwd=directory, env=env, stdout=stream, stderr=subprocess.STDOUT)
        try:
            deadline = time.monotonic() + 10
            while True:
                try:
                    with socket.create_connection(("127.0.0.1", port), timeout=1):
                        pass
                    break
                except OSError:
                    if process.poll() is not None or time.monotonic() >= deadline:
                        raise RuntimeError("The daemon did not start") from None
                    time.sleep(0.1)
            time.sleep(0.4)
        finally:
            process.terminate()
            try:
                process.wait(timeout=10)
            except subprocess.TimeoutExpired:
                process.kill()
                process.wait()
                raise
    for target in (console, directory / "client.log"):
        text = target.read_text(errors="replace")
        if "control proxy: invalid URL" not in text:
            raise RuntimeError(f"Missing safe configuration error in {target.name}")
        if MARKER in text:
            raise RuntimeError(f"Credentials exposed in {target.name}")
        if any("ERRO" in line and "EOF" in line and "connection" in line for line in text.splitlines()):
            raise RuntimeError(f"Empty client reported as failure in {target.name}")


if __name__ == "__main__":
    with tempfile.TemporaryDirectory() as state:
        check(Path(state))
    print("Both log targets passed the control proxy and empty client checks.")
