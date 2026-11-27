#!/bin/bash
# runs inside the emulator
P=com.seif.netmeter
mkdir -p out
adb install -r NetMeter.apk > out/install.txt 2>&1
adb shell pm grant $P android.permission.POST_NOTIFICATIONS
adb shell pm grant $P android.permission.ACCESS_FINE_LOCATION
adb shell appops set $P GET_USAGE_STATS allow
adb logcat -c
adb shell am start -n $P/.MainActivity
sleep 1; adb exec-out screencap -p > out/s0_splash.png
sleep 2; adb exec-out screencap -p > out/s1_splash2.png
sleep 4; adb exec-out screencap -p > out/s2_overview.png
for i in 1 2 3; do
  adb shell input tap $((180 + (i-1)*0)) 2250 >/dev/null 2>&1
done
adb shell wm size > out/size.txt
sleep 1
adb logcat -d > out/logcat_full.txt
grep -E "AndroidRuntime|FATAL|Process: $P|NetMeter" out/logcat_full.txt > out/crash.txt
adb shell pidof $P > out/pid.txt
exit 0
