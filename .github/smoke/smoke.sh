#!/bin/bash
# Emülatörde Alışkanlık Takibi'ni kurar, örnek veriyle bütün ekranları açar, yazı girişini ve
# dokunmaları dener; ekran görüntüsü, arayüz dökümü ve çökme kaydı toplar.
set -u
OUT=smoke-out; mkdir -p $OUT
adb root || true; sleep 4; adb wait-for-device
adb install -r -g app/build/outputs/apk/debug/app-debug.apk 2>&1 | tee $OUT/install.txt
adb logcat -c
P=com.dragony.aliskanliktakibi
shot() { sleep "$2"; adb exec-out screencap -p > $OUT/$1.png; }
dump() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb shell cat /sdcard/ui.xml > $OUT/$1.xml; }
# Tap the center of the first node whose text or content-desc contains $1
tapt() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  local b
  b=$(adb shell cat /sdcard/ui.xml | python3 -c "
import sys,re
s=sys.stdin.read(); ts=sys.argv[1].split('|')
for m in re.finditer(r'<node [^>]*>', s):
    n=m.group(0)
    tx=re.search(r' text=\"([^\"]*)\"', n); cd=re.search(r'content-desc=\"([^\"]*)\"', n)
    if any((tx and t in tx.group(1)) or (cd and t in cd.group(1)) for t in ts):
        b=re.search(r'bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"', n)
        if b:
            x1,y1,x2,y2=map(int,b.groups()); print((x1+x2)//2,(y1+y2)//2); break
" "$1")
  echo "tap '$1' -> $b" >> $OUT/steps.txt
  [ -n "$b" ] && adb shell input tap $b
}
# Like tapt, but scrolls down (up to 6 times) until the text shows
tapscroll() {
  for i in 1 2 3 4 5 6; do
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
    if adb shell cat /sdcard/ui.xml | grep -qE "$1"; then tapt "$1"; return; fi
    adb shell input swipe 160 500 160 300 400; sleep 1
  done
  echo "not found: $1" >> $OUT/steps.txt
}
tapid() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  local b
  b=$(adb shell cat /sdcard/ui.xml | python3 -c "
import sys,re
s=sys.stdin.read(); t=sys.argv[1]
for m in re.finditer(r'<node [^>]*>', s):
    n=m.group(0)
    if 'resource-id=\"'+t+'\"' in n:
        b=re.search(r'bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"', n)
        x1,y1,x2,y2=map(int,b.groups()); print((x1+x2)//2,(y1+y2)//2); break
" "$1")
  echo "tapid '$1' -> $b" >> $OUT/steps.txt
  [ -n "$b" ] && adb shell input tap $b
}

# Turkish UI (retry until the system reports it)
for i in 1 2 3 4 5; do
  adb shell cmd locale set-app-locales $P --user 0 --locales tr-TR >> $OUT/steps.txt 2>&1
  sleep 2
  adb shell cmd locale get-app-locales $P --user 0 2>&1 | tee -a $OUT/steps.txt | grep -q tr && break
done

# 1) Empty state
adb shell am start -W -n $P/.ui.MainActivity >> $OUT/steps.txt 2>&1
shot 01-empty 5
adb shell am force-stop $P

# 2) Sample data: 4 habits with ~60 days of history
python3 - > $OUT/seed.json <<'PY'
import json, datetime, random
random.seed(7)
today = datetime.date.today()
ep = lambda d: (d - datetime.date(1970,1,1)).days
def hist(p, target=1, days=70, skip_today=True):
    c = {}
    for i in range(days, -1, -1):
        d = today - datetime.timedelta(days=i)
        if i == 0 and skip_today: continue
        if random.random() < p: c[str(ep(d))] = target if target == 1 else random.randint(max(1,target-3), target)
    return c
habits = [
  dict(id="h1", name="Su iç", emoji="💧", color=6, freq="daily", days=127, perWeek=3, target=8, unit="bardak",
       reminders=[600, 900], remindersOn=True, note="Günde en az 8 bardak.", created=ep(today)-70, archived=False, order=0, counts=hist(0.85, 8)),
  dict(id="h2", name="Kitap oku", emoji="📚", color=7, freq="daily", days=127, perWeek=3, target=1, unit="",
       reminders=[1290], remindersOn=True, note="", created=ep(today)-70, archived=False, order=1, counts=hist(0.9)),
  dict(id="h3", name="Spor yap", emoji="💪", color=3, freq="weekly", days=127, perWeek=3, target=1, unit="",
       reminders=[], remindersOn=False, note="", created=ep(today)-50, archived=False, order=2, counts=hist(0.45, 1, 50)),
  dict(id="h4", name="Meditasyon", emoji="🧘", color=4, freq="days", days=0b0011111, perWeek=3, target=1, unit="",
       reminders=[480], remindersOn=True, note="", created=ep(today)-30, archived=False, order=3, counts=hist(0.7, 1, 30)),
]
print(json.dumps(dict(app="aliskanlik-takibi", version=1, habits=habits), ensure_ascii=False))
PY
adb push $OUT/seed.json /data/local/tmp/seed.json >> $OUT/steps.txt 2>&1
adb shell "run-as $P sh -c 'mkdir -p files && cp /data/local/tmp/seed.json files/habit_data.json'" >> $OUT/steps.txt 2>&1 || \
  adb shell "mkdir -p /data/data/$P/files && cp /data/local/tmp/seed.json /data/data/$P/files/habit_data.json && chmod 666 /data/data/$P/files/habit_data.json"

for mode in no yes; do
  adb shell cmd uimode night $mode; sleep 2
  adb shell am start -W -n $P/.ui.MainActivity >> $OUT/steps.txt 2>&1
  shot 02-main-$mode 5
  dump 02-main-$mode
  adb shell input swipe 160 560 160 120 300; shot 03-main-scroll-$mode 2
  adb shell input swipe 160 200 160 600 300; sleep 1
  adb shell input tap 228 135; shot 04-stats-$mode 3
  adb shell input swipe 160 560 160 100 300; shot 05-stats2-$mode 2
  adb shell input swipe 160 560 160 100 300; shot 06-stats3-$mode 2
  adb shell am force-stop $P; sleep 1
  adb shell am start -W -n $P/.ui.HabitDetailActivity --es habit_id h1 >> $OUT/steps.txt 2>&1
  shot 07-detail-$mode 4
  adb shell input swipe 160 560 160 100 300; shot 08-detail2-$mode 2
  adb shell input swipe 160 560 160 100 300; shot 09-detail3-$mode 2
  adb shell am force-stop $P; sleep 1
  adb shell am start -W -n $P/.ui.SettingsActivity >> $OUT/steps.txt 2>&1
  shot 10-settings-$mode 4
  adb shell input swipe 160 560 160 100 300; shot 11-settings2-$mode 2
  adb shell input swipe 160 560 160 100 300; shot 12-settings3-$mode 2
  adb shell am force-stop $P; sleep 1
done

# 3) One-tap check on the main screen (yes/no habit and counted habit)
adb shell am start -W -n $P/.ui.MainActivity >> $OUT/steps.txt 2>&1; sleep 3
tapt "Kitap oku. İşaretlemek|Kitap oku. Tap"; sleep 1
tapt "Su iç. İşaretlemek|Su iç. Tap"; sleep 1
tapt "Su iç. İşaretlemek|Su iç. Tap"; shot 13-after-taps 2
dump 13-after-taps
# hold on the counted habit's check: number dialog, type a value
adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
# Long press = swipe in place
B=$(adb shell cat /sdcard/ui.xml | python3 -c "
import sys,re
s=sys.stdin.read()
for m in re.finditer(r'<node [^>]*>', s):
    n=m.group(0)
    if 'Su iç. İşaretlemek' in n or 'Su iç. Tap' in n:
        b=re.search(r'bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"', n); x1,y1,x2,y2=map(int,b.groups()); print((x1+x2)//2,(y1+y2)//2); break
")
[ -n "$B" ] && adb shell input swipe $B $B 900
shot 14-number-dialog 2
adb shell input keyevent KEY_MOVE_END; adb shell input keyevent 67; adb shell input keyevent 67; adb shell input keyevent 67
adb shell input text 6
dump 14-number-dialog
adb shell input keyevent 66; shot 15-after-number 2
adb shell am force-stop $P; sleep 1

# 4) Editor: new habit, type a name, open goal and time dialogs, save
adb shell am start -W -n $P/.ui.EditHabitActivity >> $OUT/steps.txt 2>&1
shot 16-edit-new 4
tapid "$P:id/habit_edit_name"; sleep 1
adb shell input text "Yuruyus"
dump 16-edit-typed
shot 17-edit-typed 1
adb shell input keyevent 66; sleep 1
tapscroll "Özel|Custom"; shot 18-goal-dialog 2
adb shell input text 12; dump 18-goal-dialog
tapt "Tamam|OK"; sleep 1
shot 18b-goal-set 1
tapscroll "Bana hatırlat|Remind me"; sleep 1
shot 19-edit-reminders 2
tapscroll "Saat ekle|Add time"; shot 20-time-dialog 2
adb shell input text 1830; dump 20-time-dialog
tapt "Tamam|OK"; sleep 1
shot 21-edit-bottom 2
for i in 1 2 3 4 5; do adb shell input swipe 160 150 160 600 200; done; sleep 1
tapt "Kaydet|Save"; sleep 2
shot 22-after-save 2
dump 22-after-save

# 5) Edit an existing habit (archive/delete rows) and the delete dialog
adb shell am start -W -n $P/.ui.EditHabitActivity --es habit_id h2 >> $OUT/steps.txt 2>&1; sleep 3
adb shell input swipe 160 560 160 60 200; adb shell input swipe 160 560 160 60 200; adb shell input swipe 160 560 160 60 200
shot 23-edit-existing 2
tapscroll "Alışkanlığı sil|Delete habit"; shot 24-delete-dialog 2
adb shell input keyevent 4
adb shell am force-stop $P

# 6) Reminder notification (fire the alarm action directly)
adb shell am broadcast -n $P/.notify.HabitReminderReceiver -a com.dragony.aliskanliktakibi.action.REMIND --es habit_id h4 >> $OUT/steps.txt 2>&1
sleep 2; adb shell cmd statusbar expand-notifications; shot 25-notification 3
adb shell cmd statusbar collapse

# English
adb shell cmd locale set-app-locales $P --user 0 --locales en-US 2>/dev/null || true
adb shell am start -W -n $P/.ui.MainActivity >> $OUT/steps.txt 2>&1
shot 26-main-en 5

adb shell dumpsys alarm | grep -A3 "$P" | head -40 > $OUT/alarms.txt
adb logcat -d -b crash > $OUT/crash.txt
adb logcat -d '*:E' > $OUT/errors.txt
adb logcat -d > $OUT/full.txt
echo "--- crash buffer ---"; head -150 $OUT/crash.txt
grep -iE "aliskanlik|AndroidRuntime|FATAL" $OUT/full.txt | head -80
