#include <Wire.h>
#include <math.h>

static const uint8_t MPU_ADDR = 0x68;
static const int SDA_PIN = 0;
static const int SCL_PIN = 3;

bool writeReg(uint8_t reg, uint8_t value) {
  Wire.beginTransmission(MPU_ADDR);
  Wire.write(reg);
  Wire.write(value);
  return Wire.endTransmission() == 0;
}

bool read14(int16_t &ax, int16_t &ay, int16_t &az) {
  Wire.beginTransmission(MPU_ADDR);
  Wire.write(0x3B);
  if (Wire.endTransmission(false) != 0) return false;
  if (Wire.requestFrom(MPU_ADDR, (uint8_t)6) != 6) return false;
  ax = (int16_t)((Wire.read() << 8) | Wire.read());
  ay = (int16_t)((Wire.read() << 8) | Wire.read());
  az = (int16_t)((Wire.read() << 8) | Wire.read());
  return true;
}

void setup() {
  Serial.begin(115200);
  delay(700);
  Wire.begin(SDA_PIN, SCL_PIN);
  Wire.setClock(400000);
  if (!writeReg(0x6B, 0x00)) {
    Serial.println("ERROR,MPU6050_NOT_FOUND");
    while (true) delay(1000);
  }
  delay(100);
  Serial.println("JARVIS_MPU6050_READY");
}

void loop() {
  int16_t ax, ay, az;
  if (read14(ax, ay, az)) {
    float x = atan2f((float)ay, (float)az) * 57.2957795f;
    float y = atan2f(-(float)ax, sqrtf((float)ay * ay + (float)az * az)) * 57.2957795f;
    Serial.print("TILT,");
    Serial.print(x, 2);
    Serial.print(",");
    Serial.println(y, 2);
  } else {
    Serial.println("ERROR,I2C_READ");
  }
  delay(50);
}
