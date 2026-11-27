#!/bin/bash
P=com.seif.netmeter
mkdir -p out
adb install -r NetMeter.apk > out/install.txt 2>&1
adb shell wm size > out/wm.txt
SZ=$(adb shell wm size | grep -o '[0-9]*x[0-9]*' | tail -1); W=${SZ%x*}; H=${SZ#*x}
Y=$((H*94/100))
tap() { adb shell input tap $1 $2; sleep 2; }
# Phase A: fresh install, no permissions
adb logcat -c
adb shell am start -n $P/.MainActivity
sleep 2; adb exec-out screencap -p > out/a0_fresh_splash.png
sleep 6; adb exec-out screencap -p > out/a1_fresh_after.png
sleep 2; adb exec-out screencap -p > out/a2_fresh_after2.png
adb shell pidof $P > out/a_pid.txt
adb logcat -d > out/a_logcat.txt
grep -E "FATAL EXCEPTION|Process: $P" out/a_logcat.txt > out/a_crash.txt
adb shell dumpsys alarm | grep -B1 -A4 $P > out/a_alarm.txt
adb shell dumpsys package $P | grep -E "POST_NOTIFICATIONS|SCHEDULE_EXACT|USE_EXACT" > out/a_perms.txt
adb shell appops get $P > out/a_appops.txt
adb shell am force-stop $P
# Phase B: permissions granted
adb shell pm grant $P android.permission.POST_NOTIFICATIONS
adb shell pm grant $P android.permission.ACCESS_FINE_LOCATION
adb shell appops set $P GET_USAGE_STATS allow
adb logcat -c
adb shell am start -n $P/.MainActivity
sleep 1; adb exec-out screencap -p > out/s0_splash_a.png
sleep 1; adb exec-out screencap -p > out/s0_splash_b.png
sleep 1; adb exec-out screencap -p > out/s0_splash_c.png
sleep 4; adb exec-out screencap -p > out/s1_overview.png
tap $((W*37/100)) $Y; adb exec-out screencap -p > out/s2_networks.png
tap $((W*62/100)) $Y; adb exec-out screencap -p > out/s3_apps.png
tap $((W*87/100)) $Y; adb exec-out screencap -p > out/s4_settings.png
adb shell input swipe $((W/2)) $((H*70/100)) $((W/2)) $((H*20/100)); sleep 1
adb shell input swipe $((W/2)) $((H*70/100)) $((W/2)) $((H*20/100)); sleep 1
adb exec-out screencap -p > out/s5_settings_bottom.png
find_tap() { for n in 1 2 3 4 5; do adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; XY=$(adb exec-out cat /sdcard/u.xml | python3 -c "
import sys,re
x=sys.stdin.read()
m=re.search(r'text=\"$1\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]',x)
print((int(m.group(1))+int(m.group(3)))//2,(int(m.group(2))+int(m.group(4)))//2) if m else print('')"); if [ -n "$XY" ]; then adb shell input tap $XY; sleep 2; return 0; fi; adb shell input swipe $((W/2)) $((H*70/100)) $((W/2)) $((H*30/100)); sleep 1; done; return 1; }
find_tap "Dark"; adb exec-out screencap -p > out/s5b_dark.png
find_tap "Deutsch"; adb exec-out screencap -p > out/s5c_deutsch.png
find_tap "English"; find_tap "Light"; adb exec-out screencap -p > out/s5d_light.png
adb logcat -d > out/logcat_settings.txt; grep -E 'FATAL EXCEPTION|Process: com.seif.netmeter' -A25 out/logcat_settings.txt | head -60 > out/settings_crash.txt; adb shell pidof $P > out/settings_pid.txt
tap $((W*12/100)) $Y; adb exec-out screencap -p > out/s6_overview2.png
# Known-transfer accuracy test: 100 MB (104857600 B) and 300 MB from host
cat > srv.py <<'PYEOF'
import socket
N=1500000000
s=socket.socket(); s.setsockopt(socket.SOL_SOCKET,socket.SO_REUSEADDR,1); s.bind(("0.0.0.0",8001)); s.listen(1)
c,_=s.accept()
chunk=b"x"*65536; sent=0
while sent<N:
    n=min(len(chunk),N-sent); c.sendall(chunk[:n]); sent+=n
c.close()
PYEOF
setsid nohup python3 srv.py >/dev/null 2>&1 </dev/null &
sleep 2
dump() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb exec-out cat /sdcard/u.xml | grep -o 'text="[^"]*"' | head -60 | tr '\n' ' '; echo; }
adb shell input keyevent KEYCODE_HOME; adb shell am start -n $P/.MainActivity; sleep 5
adb shell cat /proc/net/dev | grep wlan0 > out/procnet_before.txt; date +%s > out/t_before.txt
echo "BEFORE" > out/acc.txt; dump >> out/acc.txt
adb exec-out screencap -p > out/acc0.png
(timeout 200 adb shell "nc 10.0.2.2 8001 > /dev/null" > out/wget1.txt 2>&1) &
NCPID=$!
sleep 10; adb exec-out screencap -p > out/speed1.png; dump > out/speed1.txt
sleep 5; adb exec-out screencap -p > out/speed2.png; dump > out/speed2.txt
wait $NCPID
adb shell am start -n $P/.MainActivity; sleep 20
adb shell cat /proc/net/dev | grep wlan0 > out/procnet_after.txt
echo "AFTER_1500000000_BYTES_PAYLOAD" >> out/acc.txt; dump >> out/acc.txt
adb exec-out screencap -p > out/acc1.png
adb shell dumpsys netstats | grep -i "wlan\|ident=" | head -5 >> out/acc.txt
# open calendar: tap Custom chip area (scrolled row); best effort
adb shell dumpsys alarm | grep -B1 -A4 $P > out/b_alarm.txt
adb shell dumpsys notification | grep -A3 "pkg=$P" > out/b_notif.txt
# Delivery test: fire the midnight receiver directly
adb shell am broadcast -n $P/.AlarmReceiver > out/b_bcast.txt 2>&1
sleep 3; adb exec-out screencap -p > out/s7_after_bcast.png
adb shell dumpsys notification --noredact | grep -E "pkg=$P|NotificationRecord" -A6 > out/b_notif_after.txt
adb logcat -d > out/logcat_full.txt
grep -E "FATAL EXCEPTION|Process: $P" out/logcat_full.txt > out/crash.txt
adb shell pidof $P > out/pid.txt
# Phase C: real midnight delivery test by moving the clock to 23:59:40
adb root >/dev/null 2>&1; sleep 3
adb shell settings put global auto_time 0
adb shell "date 112723592026.40" > out/c_date.txt 2>&1
adb shell cmd notification cancel_all >/dev/null 2>&1
sleep 40
adb shell dumpsys alarm | grep -B1 -A3 $P > out/c_alarm.txt
adb shell dumpsys notification --noredact | grep -A12 "pkg=$P" > out/c_notif.txt
adb exec-out screencap -p > out/c_shade.png
adb shell cmd statusbar expand-notifications; sleep 2; adb exec-out screencap -p > out/c_shade2.png
adb logcat -d | grep -i "netmeter" | grep -iE "alarm|exception|error" | tail -20 > out/c_log.txt
if [ -s out/crash.txt ] || [ -s out/settings_crash.txt ] || [ -s out/a_crash.txt ] || [ ! -s out/pid.txt ]; then echo FAIL > out/verdict.txt; exit 1; fi
echo PASS > out/verdict.txt
exit 0
