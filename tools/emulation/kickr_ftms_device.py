#!/usr/bin/env python3
"""Emulated Wahoo KICKR CORE-style FTMS trainer for the Android emulator's BLE gRPC mesh.

Uses only Bluetooth SIG standard services (official assigned numbers):
  Fitness Machine 0x1826, Indoor Bike Data 0x2AD2, Control Point 0x2AD9,
  Fitness Machine Feature 0x2ACC, Battery Service 0x180F / Battery Level 0x2A19.
No proprietary Wahoo commands are claimed. This is an emulator pre-check, not hardware acceptance.
"""
import os, sys, time, queue, struct, threading, logging
GEN = "/mnt/artix/alma-large/wegweiser/grpc-gen"
sys.path.insert(0, GEN)
import grpc
from concurrent import futures
import emulated_bluetooth_pb2 as eb
import emulated_bluetooth_pb2_grpc as eb_grpc
import emulated_bluetooth_device_pb2 as dev
import emulated_bluetooth_device_pb2_grpc as dev_grpc
import grpc_endpoint_description_pb2 as ep
from google.protobuf import empty_pb2

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(message)s",
                    handlers=[logging.StreamHandler(),
                              logging.FileHandler("/mnt/artix/alma-large/wegweiser/logs/ble-device.log")])
log = logging.getLogger("kickr")

FTMS=0x1826; DATA=0x2AD2; CP=0x2AD9; FEATURE=0x2ACC; BATT_SVC=0x180F; BATT=0x2A19

def indoor_frame(speed_kmh, cadence_rpm, power_w):
    speed=int(round(speed_kmh*100)); cad=int(round(cadence_rpm*2))
    return struct.pack("<HHHH", 0x0044, speed, cad, power_w & 0xFFFF)

class Trainer(dev_grpc.GattDeviceServiceServicer):
    def __init__(self):
        self.control=False; self.target_power=0; self.running=False
        self.cp_queue=queue.Queue()
    def _uuid(self, req):
        return req.callback_id.id
    def OnCharacteristicReadRequest(self, req, ctx):
        u=self._uuid(req)
        if u==BATT: data=bytes([87])
        elif u==FEATURE: data=bytes(8)  # no optional target-setting features claimed
        elif u==DATA: data=indoor_frame(27.5, 90.0, self.target_power if self.running else 0)
        else:
            return dev.CharacteristicValueResponse(status=dev.CharacteristicValueResponse.GATT_STATUS_FAILURE)
        log.info("READ uuid=%04x data=%s", u, data.hex())
        return dev.CharacteristicValueResponse(status=dev.CharacteristicValueResponse.GATT_STATUS_SUCCESS, data=data)
    def OnCharacteristicWriteRequest(self, req, ctx):
        u=self._uuid(req); data=req.data
        log.info("WRITE uuid=%04x data=%s", u, data.hex())
        if u==CP and len(data)>=1:
            op=data[0]
            if op==0x00: self.control=True; resp=bytes([0x80,0x00,0x01])
            elif op==0x01: self.control=False; self.target_power=0; self.running=False; resp=bytes([0x80,0x01,0x01])
            elif op==0x05:
                if not self.control: resp=bytes([0x80,0x05,0x05])
                else:
                    self.target_power=struct.unpack("<h", data[1:3])[0]; resp=bytes([0x80,0x05,0x01])
            elif op==0x07:
                if not self.control: resp=bytes([0x80,0x07,0x05])
                else: self.running=True; resp=bytes([0x80,0x07,0x01])
            elif op==0x08: self.running=False; resp=bytes([0x80,0x08,0x01])
            else: resp=bytes([0x80,op,0x02])
            self.cp_queue.put(resp)
            log.info("CP_RESP %s", resp.hex())
        return dev.CharacteristicValueResponse(status=dev.CharacteristicValueResponse.GATT_STATUS_SUCCESS, data=b"")
    def OnCharacteristicObserveRequest(self, req, ctx):
        u=self._uuid(req)
        log.info("OBSERVE uuid=%04x", u)
        if u==CP:
            while True:
                try: resp=self.cp_queue.get(timeout=1.0)
                except queue.Empty: continue
                yield dev.CharacteristicValueResponse(status=dev.CharacteristicValueResponse.GATT_STATUS_SUCCESS, data=resp)
        elif u==DATA:
            while True:
                power=self.target_power if self.running else 0
                speed=27.5 if self.running else 0.0
                yield dev.CharacteristicValueResponse(status=dev.CharacteristicValueResponse.GATT_STATUS_SUCCESS,
                                                       data=indoor_frame(speed, 90.0, power))
                time.sleep(1.0)
        else:
            return
    def OnConnectionStateChange(self, req, ctx):
        log.info("CONN %s", req.new_state)
        return empty_pb2.Empty()

def char(uuid, props, perms):
    return dev.GattCharacteristic(uuid=dev.Uuid(id=uuid), properties=props, permissions=perms)

def main():
    trainer=Trainer()
    server=grpc.server(futures.ThreadPoolExecutor(max_workers=8))
    dev_grpc.add_GattDeviceServiceServicer_to_server(trainer, server)
    server.add_insecure_port("127.0.0.1:8556")
    server.start()
    log.info("GATT device serving on 127.0.0.1:8556")
    profile=dev.GattProfile(services=[
        dev.GattService(uuid=dev.Uuid(id=FTMS), service_type=dev.GattService.SERVICE_TYPE_PRIMARY, characteristics=[
            char(FEATURE,0x02,0x01), char(DATA,0x02|0x10,0x01), char(CP,0x08|0x20,0x10),
        ]),
        dev.GattService(uuid=dev.Uuid(id=BATT_SVC), service_type=dev.GattService.SERVICE_TYPE_PRIMARY, characteristics=[
            char(BATT,0x02,0x01),
        ]),
    ])
    device=dev.GattDevice(
        endpoint=ep.Endpoint(target="127.0.0.1:8556"),
        advertisement=dev.Advertisement(device_name="KICKR CORE EMU",
            connection_mode=dev.Advertisement.CONNECTION_MODE_UNDIRECTED,
            discovery_mode=dev.Advertisement.DISCOVERY_MODE_GENERAL),
        profile=profile)
    with grpc.insecure_channel("127.0.0.1:8554") as ch:
        stub=eb_grpc.EmulatedBluetoothServiceStub(ch)
        status=stub.registerGattDevice(device, timeout=15)
        log.info("REGISTERED identity=%s", status.callback_device_id.identity)
    server.wait_for_termination()

if __name__=="__main__":
    main()
