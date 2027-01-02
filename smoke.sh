mkdir -p shots
adb shell wm size 720x1600; adb shell wm density 320
adb install -r app/build/outputs/apk/release/app-release.apk
for n in 1 2 3; do
  ffmpeg -v error -y -f lavfi -i sine=frequency=$((200*n)):duration=90 -metadata title="Tone $n" -metadata artist="Tester" t$n.mp3
  adb push t$n.mp3 /sdcard/Music/
  adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Music/t$n.mp3
done
adb shell pm grant com.yup.music android.permission.READ_EXTERNAL_STORAGE
shot(){ sleep ${2:-3}; adb exec-out screencap -p > shots/$1.png; }
adb logcat -c
adb shell am start -W -n com.yup.music/.MainActivity
shot 1_home 12
adb shell uiautomator dump /sdcard/u.xml; adb pull /sdcard/u.xml u.xml
read X Y B <<< $(python3 - <<'P'
import re
s=open('u.xml').read()
b=lambda m:list(map(int,m))
root=b(re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',s).groups())
m=b(re.search(r'text="Tone 1"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',s).groups())
print((m[0]+m[2])//2,(m[1]+m[3])//2,root[3])
P
)
echo "song at $X $Y, bottom $B"
adb shell input tap $X $Y; shot 2_playing 4
adb shell input tap 250 $((B-250)); shot 3_player 4
adb shell input swipe 360 800 360 250 250; shot 4_lyrics 4
adb shell input keyevent 4; sleep 2
adb shell input tap 628 1446; shot 5_settings 5
adb shell input swipe 360 1150 360 450 300; shot 6_settings_bottom 4
adb shell input tap 91 1446; sleep 3
adb shell am force-stop com.yup.music
adb shell am start -W -n com.yup.music/.MainActivity
shot 9_reopened 8
adb shell input tap $X $Y; sleep 3
adb shell input tap 250 $((B-250)); shot 7_player 4
adb shell input keyevent 4; sleep 2
adb shell cmd statusbar expand-notifications; shot x_notification 4
adb shell cmd statusbar collapse
adb shell monkey -p com.yup.music --throttle 80 --pct-syskeys 0 -s 7 1500 > shots/monkey.txt 2>&1
adb logcat -d -b crash > shots/crash.txt
adb logcat -d | grep -E "FATAL EXCEPTION|ANR in com.yup" -A12 | head -60 >> shots/crash.txt
true
