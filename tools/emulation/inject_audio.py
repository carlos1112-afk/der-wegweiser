#!/usr/bin/env python3
"""Injects a WAV into the Android emulator microphone via gRPC injectAudio (16 kHz mono S16)."""
import sys, os, subprocess, time
GEN="/mnt/artix/alma-large/wegweiser/grpc-gen"; sys.path.insert(0,GEN)
import grpc
import emulator_controller_pb2 as ec
import emulator_controller_pb2_grpc as ec_grpc

def main(wav, port=8554):
    raw=subprocess.run(["ffmpeg","-v","error","-i",wav,"-f","s16le","-ac","1","-ar","16000","-"],
                       capture_output=True, check=True).stdout
    fmt=ec.AudioFormat(format=ec.AudioFormat.AUD_FMT_S16, channels=ec.AudioFormat.Mono,
                       samplingRate=16000, mode=ec.AudioFormat.MODE_UNSPECIFIED)
    frame=960  # 30 ms @ 16 kHz mono s16
    def packets():
        for i in range(0,len(raw),frame):
            yield ec.AudioPacket(format=fmt, timestamp=int(time.time()*1e6), audio=raw[i:i+frame])
    with grpc.insecure_channel(f"127.0.0.1:{port}") as ch:
        stub=ec_grpc.EmulatorControllerStub(ch)
        stub.injectAudio(packets(), timeout=60)
    print(f"injected {len(raw)} bytes from {os.path.basename(wav)}")

if __name__=="__main__":
    main(sys.argv[1], int(sys.argv[2]) if len(sys.argv)>2 else 8554)
