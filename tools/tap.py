"""Нажимает элемент по тексту или описанию. Только для CI."""
import re, subprocess, sys, time

want = sys.argv[1]
for _ in range(12):
    xml = subprocess.run(["adb", "exec-out", "uiautomator", "dump", "/dev/tty"], capture_output=True).stdout.decode("utf-8", "ignore")
    for name in ("Wait", want):
        m = re.search(r'(?:text|content-desc)="%s"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"' % re.escape(name), xml)
        if m:
            a, b, c, d = map(int, m.groups())
            subprocess.check_call(["adb", "shell", "input", "tap", str((a + c) // 2), str((b + d) // 2)])
            if name == want:
                sys.exit(0)
            time.sleep(1)
            break
    time.sleep(1.5)
sys.exit(f"Не найдено: {want}")
