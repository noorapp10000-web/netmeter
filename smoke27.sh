#!/bin/bash
# Android 8.1 (API 27) install + launch + group smoke
P=com.seif.netmeter
mkdir -p out27
adb install -r NetMeter.apk > out27/install.txt 2>&1
SZ=$(adb shell wm size | grep -o '[0-9]*x[0-9]*' | tail -1); W=${SZ%x*}; H=${SZ#*x}
Y=$((H*94/100))
tapt() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; XY=$(adb exec-out cat /sdcard/u.xml | python3 -c "
import sys,re
x=sys.stdin.read()
m=re.search(r'text=\"$1\"[^>]*bounds=\"\[(\\d+),(\\d+)\]\[(\\d+),(\\d+)\]',x)
print((int(m.group(1))+int(m.group(3)))//2,(int(m.group(2))+int(m.group(4)))//2) if m else print('')"); if [ -n "$XY" ]; then adb shell input tap $XY; sleep 2; return 0; fi; return 1; }
adb logcat -c
adb shell am start -n $P/.MainActivity; sleep 10
adb exec-out screencap -p > out27/a1_picker.png
tapt "Continue"; sleep 2
adb shell input tap $((W*50/100)) $((H*39/100)); adb shell input text Seif; sleep 1
adb shell input keyevent 111; sleep 1; tapt "Continue"; sleep 3
adb exec-out screencap -p > out27/a2_onboarding.png
adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb exec-out cat /sdcard/u.xml | grep -c "Let's get you set up" > out27/a_onb.txt
adb shell pm grant $P android.permission.ACCESS_FINE_LOCATION
adb shell appops set $P GET_USAGE_STATS allow
adb shell dumpsys deviceidle whitelist +$P > out27/whitelist.txt 2>&1
adb shell am force-stop $P; adb shell am start -n $P/.MainActivity; sleep 10
adb exec-out screencap -p > out27/b1_main.png
adb shell input tap $((W*70/100)) $Y; sleep 3
adb exec-out screencap -p > out27/b2_group.png
tapt "Create group"; sleep 4
adb exec-out screencap -p > out27/b3_created.png
adb shell input tap $((W*30/100)) $Y; sleep 2; adb exec-out screencap -p > out27/b4_networks.png
adb shell input tap $((W*50/100)) $Y; sleep 2; adb exec-out screencap -p > out27/b5_apps.png
adb shell input tap $((W*90/100)) $Y; sleep 2; adb exec-out screencap -p > out27/b6_settings.png
adb shell getprop ro.build.version.sdk > out27/sdk.txt
adb shell pidof $P > out27/pid.txt
adb logcat -d > out27/logcat.txt
grep -E "FATAL EXCEPTION|Process: $P" out27/logcat.txt > out27/crash.txt
if grep -q Success out27/install.txt && [ ! -s out27/crash.txt ] && [ -s out27/pid.txt ]; then echo PASS > out27/verdict.txt; else echo FAIL > out27/verdict.txt; exit 1; fi
