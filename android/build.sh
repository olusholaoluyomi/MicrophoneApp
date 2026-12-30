#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
SOUND=../mobile/modules/live-mic/android/src/main/java/com/simplepa/phonemic
APP=src/com/simplepa/phonemic
JAR=/usr/lib/android-sdk/platforms/android-23/android.jar
rm -rf out && mkdir -p out/classes out/test res/drawable-xxxhdpi

python3 - <<'PY'
from PIL import Image, ImageDraw
S = 768
im = Image.new("RGBA", (S, S), (0, 0, 0, 0))
d = ImageDraw.Draw(im)
d.rounded_rectangle((16, 16, S-16, S-16), 220, fill=(23, 23, 23, 255))
w = (174, 248, 128, 255)
d.rounded_rectangle((304, 160, 464, 430), 80, fill=w)
d.arc((234, 260, 534, 530), 0, 180, fill=w, width=36)
d.rectangle((366, 520, 402, 600), fill=w)
d.rounded_rectangle((284, 584, 484, 620), 18, fill=w)
im.resize((192, 192), Image.LANCZOS).save("res/drawable-xxxhdpi/icon.png")
PY

javac -d out/test $SOUND/{VoiceFilter,EchoRemover,HowlBreaker,BlockQueue}.java $APP/{Pen,Geometry,Scene}.java test/com/simplepa/phonemic/*.java
java -cp out/test com.simplepa.phonemic.VoiceFilterTest
espeak-ng -m -v en+f3 -s 165 -w out/speech.wav "Good evening everyone, and thank you for coming. <break time='700ms'/> Please find a seat near the front. <break time='900ms'/> The food will be served shortly, after we have heard from our special guest, who has travelled a long way to be with us tonight. <break time='800ms'/> If you came by car, please move it from the gate. <break time='600ms'/> Now, let us welcome our host, and give a big round of applause! <break time='900ms'/> My people, I greet you all. It is a joy to see so many faces here. <break time='700ms'/> We started this family meeting ten years ago, with only six chairs and one small table. <break time='900ms'/> Look at us today. Thank you, and God bless you."
java -cp out/test com.simplepa.phonemic.SpeechTest out/speech.wav
java -cp out/test com.simplepa.phonemic.RoomTest out/speech.wav
java -Djava.awt.headless=true -cp out/test com.simplepa.phonemic.Preview

javac -Xlint:-options -source 8 -target 8 -bootclasspath "$JAR" -d out/classes $SOUND/*.java $APP/*.java
dalvik-exchange --dex --min-sdk-version=23 --output=out/classes.dex out/classes
aapt package -f -M AndroidManifest.xml -S res -I "$JAR" -F out/raw.apk
(cd out && aapt add raw.apk classes.dex)
zipalign -f 4 out/raw.apk out/aligned.apk
[ -f key.jks ] || keytool -genkeypair -keystore key.jks -storepass phonemic -keypass phonemic \
  -alias app -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Phone Mic PA"
apksigner sign --ks key.jks --ks-pass pass:phonemic --out PhoneMicPA.apk out/aligned.apk
apksigner verify --verbose PhoneMicPA.apk
zipalign -c 4 PhoneMicPA.apk && echo aligned
aapt dump badging PhoneMicPA.apk
unzip -l PhoneMicPA.apk
