#!/bin/bash
P=com.seif.netmeter
mkdir -p out
adb install -r NetMeter.apk > out/install.txt 2>&1
adb shell pm grant $P android.permission.POST_NOTIFICATIONS
adb shell pm grant $P android.permission.ACCESS_FINE_LOCATION
adb shell appops set $P GET_USAGE_STATS allow
adb logcat -c
adb shell am start -n $P/.MainActivity
sleep 1; adb exec-out screencap -p > out/s0_splash_a.png
sleep 1; adb exec-out screencap -p > out/s0_splash_b.png
sleep 1; adb exec-out screencap -p > out/s0_splash_c.png
sleep 4; adb exec-out screencap -p > out/s1_overview.png
SZ=$(adb shell wm size | grep -o '[0-9]*x[0-9]*' | tail -1); W=${SZ%x*}; H=${SZ#*x}
Y=$((H*94/100))
tap() { adb shell input tap $1 $2; sleep 2; }
tap $((W*37/100)) $Y; adb exec-out screencap -p > out/s2_networks.png
tap $((W*62/100)) $Y; adb exec-out screencap -p > out/s3_apps.png
tap $((W*87/100)) $Y; adb exec-out screencap -p > out/s4_settings.png
adb shell input swipe $((W/2)) $((H*70/100)) $((W/2)) $((H*20/100)); sleep 1
adb exec-out screencap -p > out/s5_settings_bottom.png
tap $((W*12/100)) $Y; adb exec-out screencap -p > out/s6_overview2.png
adb logcat -d > out/logcat_full.txt
grep -E "AndroidRuntime|FATAL|Process: $P" out/logcat_full.txt > out/crash.txt
adb shell pidof $P > out/pid.txt
exit 0
