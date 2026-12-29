JARVIS MPU6050 OTG Live Test

এই আলাদা Android অ্যাপটি ESP32-C3-এর USB Serial/JTAG (USB OTG) থেকে TILT,x,y লাইন পড়ে 3D-স্টাইল JARVIS রোবটের মাথা/শরীর ঘোরায়।


১) হার্ডওয়্যার


ESP32-C3 Super Mini

MPU6050: VCC 3.3V, GND, SDA GPIO0, SCL GPIO3

AD0 LOW হলে I2C address 0x68

ফোনে USB OTG data cable


২) ESP32 কোড

ArduinoDroid-এ firmware/MPU6050_USB_TILT_TEST/MPU6050_USB_TILT_TEST.ino খুলে ESP32-C3-তে Upload করো। Serial baud 115200। আউটপুট: TILT,tiltX,tiltY।


৩) APK তৈরি


ZIP GitHub-এ নতুন repository-তে upload করো (ফাইলগুলো root-এ থাকবে)।

Actions tab খোলো।

Build JARVIS MPU6050 APK workflow নির্বাচন করে Run workflow চাপো।

Build শেষ হলে workflow run-এর নিচে Artifacts থেকে JARVIS-MPU6050-TEST-APK ZIP ডাউনলোড করো।

ZIP Extract করে app-debug.apk ফোনে install করো। Android চাইলে এই অ্যাপের জন্য Install unknown apps অনুমতি দাও।


৪) লাইভ পরীক্ষা


ESP32-তে test sketch upload করো।

USB OTG দিয়ে ফোনে ESP32 লাগাও।

JARVIS MPU6050 Test অ্যাপ খোলো।

CONNECT MPU6050 চাপো এবং USB permission Allow করো।

সেন্সর নড়ালে X/Y মান ও রোবটের tilt বদলাবে।


নোট


এটি এখনো source project; APK build করতে GitHub Actions চালাতে হবে।

এই সংস্করণে USB serial driver ESP32-C3 native USB Serial/JTAG VID 303A PID 1001-এর জন্য explicit CDC probe করে। বাস্তব ফোন/বোর্ডে USB OTG detection পরীক্ষা করা এখনো বাকি।

CH340/CP210x USB-UART adapter হলে default driver fallback রয়েছে।

রোবটটি WebView-এর CSS 3D transform দিয়ে আঁকা; বাহ্যিক Three.js CDN লাগে না।

এটি V8.6 firmware-এ কোনো পরিবর্তন করে না।

