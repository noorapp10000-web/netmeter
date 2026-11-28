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
tapt() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; XY=$(adb exec-out cat /sdcard/u.xml | python3 -c "
import sys,re
x=sys.stdin.read()
m=re.search(r'text=\"$1\"[^>]*bounds=\"\[(\\d+),(\\d+)\]\[(\\d+),(\\d+)\]',x)
print((int(m.group(1))+int(m.group(3)))//2,(int(m.group(2))+int(m.group(4)))//2) if m else print('')"); if [ -n "$XY" ]; then adb shell input tap $XY; sleep 2; return 0; fi; return 1; }
adb exec-out screencap -p > out/a3_picker.png
tapt "Français"; adb exec-out screencap -p > out/a4_picker_fr.png
adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb exec-out cat /sdcard/u.xml | grep -c "text=\"Continuer\"" > out/a_picker_fr_label.txt
tapt "English"; adb exec-out screencap -p > out/a5_picker_en.png
tapt "Continue"; sleep 2; adb exec-out screencap -p > out/a6_after_continue.png
tap $((W*50/100)) $((H*39/100)); adb shell input text Seif; sleep 1; adb exec-out screencap -p > out/a6b_name_typed.png
adb shell input keyevent 111; sleep 1; tapt "Continue"; sleep 2; adb exec-out screencap -p > out/a6c_after_name.png
adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb exec-out cat /sdcard/u.xml | grep -c "Let's get you set up" > out/a_onb_after_picker.txt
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
tapt() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; XY=$(adb exec-out cat /sdcard/u.xml | python3 -c "
import sys,re
x=sys.stdin.read()
m=re.search(r'text=\"$1\"[^>]*bounds=\"\[(\\d+),(\\d+)\]\[(\\d+),(\\d+)\]',x)
print((int(m.group(1))+int(m.group(3)))//2,(int(m.group(2))+int(m.group(4)))//2) if m else print('')"); if [ -n "$XY" ]; then adb shell input tap $XY; sleep 2; return 0; fi; return 1; }
# Phase B0: 3 perms granted, battery not yet: onboarding must show the 4th step
adb shell am start -n $P/.MainActivity; sleep 9
adb exec-out screencap -p > out/b0_onb_battery.png
tapt "Allow background running"; sleep 3
adb exec-out screencap -p > out/b0_battery_dialog.png
tapt "Allow"; sleep 3
adb shell dumpsys deviceidle whitelist | grep $P > out/b_battery.txt
adb shell am force-stop $P
adb logcat -c
adb shell am start -n $P/.MainActivity
sleep 1; adb exec-out screencap -p > out/s0_splash_a.png
sleep 1; adb exec-out screencap -p > out/s0_splash_b.png
sleep 1; adb exec-out screencap -p > out/s0_splash_c.png
sleep 4; adb exec-out screencap -p > out/s1_overview.png
tap $((W*30/100)) $Y; adb exec-out screencap -p > out/s2_networks.png
tap $((W*50/100)) $Y; adb exec-out screencap -p > out/s3_apps.png
tap $((W*90/100)) $Y; adb exec-out screencap -p > out/s4_settings.png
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
tap $((W*10/100)) $Y; adb exec-out screencap -p > out/s6_overview2.png
try_tap() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; XY=$(adb exec-out cat /sdcard/u.xml | python3 -c "
import sys,re
x=sys.stdin.read()
m=re.search(r'text=\"$1\"[^>]*bounds=\"\[(\\d+),(\\d+)\]\[(\\d+),(\\d+)\]',x)
print((int(m.group(1))+int(m.group(3)))//2,(int(m.group(2))+int(m.group(4)))//2) if m else print('')"); if [ -n "$XY" ]; then adb shell input tap $XY; sleep 2; return 0; fi; return 1; }
tap_first_card() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; XY=$(adb exec-out cat /sdcard/u.xml | python3 -c "
import sys,re
x=sys.stdin.read()
nodes=re.findall(r'<node [^>]*>',x)
def b(n):
    m=re.search(r'bounds=\"\[(\\d+),(\\d+)\]\[(\\d+),(\\d+)\]',n); return tuple(map(int,m.groups())) if m else None
ty=0
for n in nodes:
    if 'text=\"Total ' in n: ty=b(n)[3]
for n in nodes:
    if 'clickable=\"true\"' in n:
        bb=b(n)
        if bb and bb[1]>ty and bb[3]-bb[1]>150 and bb[2]-bb[0]>500:
            print((bb[0]+bb[2])//2,(bb[1]+bb[3])//2); break")
 if [ -n "$XY" ]; then adb shell input tap $XY; sleep 2; return 0; fi; return 1; }
# F1: live speed notification toggle + widget pin
tap $((W*90/100)) $Y
for i in 1 2 3 4 5 6; do adb shell input swipe $((W/2)) $((H*30/100)) $((W/2)) $((H*75/100)); sleep 0.5; done
find_tap "Live speed in notification"; sleep 2
adb exec-out screencap -p > out/f_speed_toggle.png
find_tap "Add home screen widget"; sleep 3
adb exec-out screencap -p > out/f_widget_dialog.png
try_tap "Add to home screen" || try_tap "Add automatically" || try_tap "Add"
sleep 2
adb shell input keyevent KEYCODE_HOME; sleep 3
adb exec-out screencap -p > out/f_home_widget.png
adb shell input swipe $((W*85/100)) $((H/2)) $((W*15/100)) $((H/2)); sleep 2; adb exec-out screencap -p > out/f_home_widget2.png
adb shell input swipe $((W*85/100)) $((H/2)) $((W*15/100)) $((H/2)); sleep 2; adb exec-out screencap -p > out/f_home_widget3.png
adb shell dumpsys appwidget > out/f_appwidget_full.txt 2>&1; grep -i -B2 -A6 netmeter out/f_appwidget_full.txt > out/f_widget_dump.txt
adb shell am start -n $P/.MainActivity; sleep 3
adb shell dumpsys notification --noredact | grep -B2 -A10 "id=41" > out/f_speed_notif_idle.txt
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
adb shell cmd statusbar expand-notifications; sleep 2
adb exec-out screencap -p > out/f_shade.png
adb shell dumpsys notification --noredact | grep -B2 -A14 "id=41" > out/f_speed_notif.txt
adb shell cmd statusbar collapse; sleep 1
wait $NCPID
adb shell am start -n $P/.MainActivity; sleep 20
adb shell cat /proc/net/dev | grep wlan0 > out/procnet_after.txt
echo "AFTER_1500000000_BYTES_PAYLOAD" >> out/acc.txt; dump >> out/acc.txt
adb exec-out screencap -p > out/acc1.png
adb shell dumpsys netstats | grep -i "wlan\|ident=" | head -5 >> out/acc.txt
# F2: networks comparison, apps limit, share card
adb shell am start -n $P/.MainActivity; sleep 3
tap $((W*30/100)) $Y; sleep 2; adb exec-out screencap -p > out/f_networks.png
tap $((W*50/100)) $Y; sleep 2; adb exec-out screencap -p > out/f_apps.png
tap_first_card; adb exec-out screencap -p > out/f_limit_dialog.png
try_tap "100 MB"; sleep 8
adb exec-out screencap -p > out/f_apps_limit.png
adb shell dumpsys notification --noredact | grep -B2 -A12 "limit" > out/f_limit_notif.txt
tap $((W*10/100)) $Y; sleep 2
try_tap "Share stats"; sleep 4
adb exec-out screencap -p > out/f_share_chooser.png
adb exec-out cat /sdcard/Android/data/$P/files/netmeter_stats.png > out/share_card.png
adb shell input keyevent KEYCODE_BACK; sleep 1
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
# Phase G: groups UI
adb logcat -c
adb shell am start -n $P/.MainActivity; sleep 3
tap $((W*70/100)) $Y; sleep 2; adb exec-out screencap -p > out/g1_group_empty.png
try_tap "Create group"; sleep 3; adb exec-out screencap -p > out/g2_group_created.png
try_tap "Invite"; sleep 3; adb exec-out screencap -p > out/g3_invite_qr.png
adb shell input keyevent KEYCODE_BACK; sleep 1
adb exec-out screencap -p > out/g4_after_back.png
adb shell dumpsys activity services $P | grep -c GroupService > out/g_service.txt
adb shell appops set $P RUN_ANY_IN_BACKGROUND deny
adb shell am force-stop $P; sleep 1
adb shell am start -n $P/.MainActivity; sleep 10
adb exec-out screencap -p > out/g5_block.png
adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb exec-out cat /sdcard/u.xml | grep -cE "NetMeter needs to run in the background|Keep running in background" > out/g_block.txt
adb shell appops get $P RUN_ANY_IN_BACKGROUND > out/g_appop.txt
adb shell appops set $P RUN_ANY_IN_BACKGROUND allow
adb shell am force-stop $P; sleep 1
adb shell am start -n $P/.MainActivity; sleep 10
adb exec-out screencap -p > out/g6_unblocked.png
adb logcat -d > out/g_logcat.txt
grep -E "FATAL EXCEPTION|Process: $P" out/g_logcat.txt > out/g_crash.txt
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
if [ ! -s out/b_battery.txt ] || [ "$(cat out/a_onb_after_picker.txt)" = "0" ] || [ ! -s out/f_speed_notif.txt ] || [ ! -s out/f_widget_dump.txt ] || [ ! -s out/f_limit_notif.txt ] || [ ! -s out/share_card.png ] || [ -s out/crash.txt ] || [ -s out/settings_crash.txt ] || [ -s out/a_crash.txt ] || [ -s out/g_crash.txt ] || [ ! -s out/pid.txt ]; then echo FAIL > out/verdict.txt; exit 1; fi
echo PASS > out/verdict.txt
exit 0
