"""Поворачивает виртуальный телефон к рамке, как это сделала бы рука. Только для CI."""
import glob, math, os, re, subprocess, sys, tempfile, time

sdk = os.environ.get("ANDROID_HOME") or os.environ["ANDROID_SDK_ROOT"]
proto = glob.glob(f"{sdk}/emulator/lib/emulator_controller.proto")[0]
out = tempfile.mkdtemp()
subprocess.check_call([sys.executable, "-m", "grpc_tools.protoc", f"-I{os.path.dirname(proto)}",
                       f"--python_out={out}", f"--grpc_python_out={out}", proto])
sys.path.insert(0, out)
import grpc
import emulator_controller_pb2 as pb
import emulator_controller_pb2_grpc as rpc

stub = rpc.EmulatorControllerStub(grpc.insecure_channel("localhost:8554"))
T = pb.PhysicalModelValue


def rotation():
    return list(stub.getPhysicalModel(T(target=T.ROTATION)).value.data)


def rotate(v):
    stub.setPhysicalModel(T(target=T.ROTATION, value=pb.ParameterValue(data=v)))


print("старт", rotation(), flush=True)
base = rotation()
yaw = pitch = tilt = prev_roll = 0.0
side = -1
SWING = 9.0
log = subprocess.Popen(["adb", "logcat", "-s", "RAKURS:I", "-v", "raw"], stdout=subprocess.PIPE, text=True)
last = 0
swing_from = None
for line in log.stdout:
    if line.startswith("SWING"):
        swing_from = time.time()
        continue
    m = re.match(r"BOX (\w+) (\S+) (\S+) (\S+) (\S+)", line)
    if not m or time.time() - last < 0.08:
        continue
    last = time.time()
    phase, x, y, roll = m[1], float(m[2]), float(m[3]), math.degrees(float(m[5]))
    if swing_from is None:
        continue
    t = time.time() - swing_from
    if t < SWING:
        # Резкие повороты в стороны: проверка, что рамка не плавает.
        a = 11 * math.sin(t * 3.2) * min(1, t)
        b = 6 * math.sin(t * 2.3) * min(1, t)
        c = 4 * math.sin(t * 1.7) * min(1, t)
        rotate([base[0] + b, base[1] + a, base[2] + c])
    elif phase == "GUIDING":
        k = 4.0
        yaw -= max(-1.0, min(1.0, x * k))
        pitch -= max(-1.0, min(1.0, y * k))
        if abs(roll) > abs(prev_roll) + 0.3:
            side = -side
        prev_roll = roll
        tilt += side * max(-0.5, min(0.5, roll * 0.2))
        v = [base[0] + pitch, base[1] + yaw, base[2] + tilt]
        rotate(v)
        print(phase, round(x, 3), round(y, 3), [round(a, 2) for a in v], flush=True)
