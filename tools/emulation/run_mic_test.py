#!/usr/bin/env python3
"""For each TTS command: start MicCommandTest, wait for the ready marker, inject the WAV into the
virtual mic via emulator gRPC, then read the instrumentation verdict. Honest pass/fail per command."""
import subprocess, sys, time, os, threading
ADB="/mnt/artix/home/carlos/Android/Sdk/platform-tools/adb"
SER="emulator-5554"
GEN="/mnt/artix/alma-large/wegweiser/grpc-gen"; sys.path.insert(0,GEN)
VENV="/mnt/artix/alma-large/wegweiser/venv-ble/bin/python"
AUDIO="/mnt/artix/alma-large/wegweiser/audio"
PKG="de.wegweiser.app.debug.test/androidx.test.runner.AndroidJUnitRunner"
CASES=[("start","START_NAVIGATION"),("stop","STOP_NAVIGATION"),("status","REPORT_STATUS"),("unknown","UNKNOWN")]

HERE=os.path.dirname(os.path.abspath(__file__))
def inject(wav):
    subprocess.run([VENV, os.path.join(HERE,"inject_audio.py"), wav], check=True)
results=[]
for name, expected in CASES:
    subprocess.run([ADB,"-s",SER,"logcat","-c"])
    proc=subprocess.Popen([ADB,"-s",SER,"shell","am","instrument","-w","-e","class",
        "de.wegweiser.app.MicCommandTest","-e","expected",expected,PKG],
        stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
    # wait for ready marker
    ready=False
    t0=time.time()
    while time.time()-t0<20:
        lc=subprocess.run([ADB,"-s",SER,"logcat","-d","-s","WegweiserMic"],capture_output=True,text=True).stdout
        if "WEGWEISER_MIC_READY "+expected in lc:
            ready=True; break
        time.sleep(0.3)
    if ready:
        time.sleep(0.5)
        try: inject(os.path.join(AUDIO,name+".wav"))
        except Exception as e: print("inject error",e)
    out,_=proc.communicate(timeout=60)
    lc=subprocess.run([ADB,"-s",SER,"logcat","-d","-s","WegweiserMic"],capture_output=True,text=True).stdout
    parsed=[l for l in lc.splitlines() if "WEGWEISER_MIC_PARSED" in l or "WEGWEISER_MIC_RESULT" in l]
    ok="OK (1 test)" in out
    results.append((name,expected,ok,ready))
    print(f"--- {name} expected={expected} ready={ready} pass={ok}")
    for l in parsed[-2:]: print("   ",l.split("WegweiserMic:")[-1].strip())
    if not ok:
        print("   verdict:", " | ".join(l for l in out.splitlines() if l.strip())[:300])
print("SUMMARY", results)
