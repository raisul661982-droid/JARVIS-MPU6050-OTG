#include <Wire.h>
#include <math.h>

// ESP32-C3 Super Mini + MPU6050 module test
// MPU6050: SDA -> GPIO0, SCL -> GPIO3, address -> 0x68
// USB Serial: 115200 baud
static const uint8_t MPU_ADDR = 0x68;
static const int SDA_PIN = 0;
static const int SCL_PIN = 3;
static const uint32_t REPORT_INTERVAL_MS = 50;

bool writeRegister(uint8_t reg, uint8_t value) {
  Wire.beginTransmission(MPU_ADDR);
  Wire.write(reg);
  Wire.write(value);
  return Wire.endTransmission() == 0;
}

bool readRegister(uint8_t reg, uint8_t &value) {
  Wire.beginTransmission(MPU_ADDR);
  Wire.write(reg);
  if (Wire.endTransmission(false) != 0) return false;
  if (Wire.requestFrom(MPU_ADDR, (uint8_t)1) != 1) return false;
  value = (uint8_t)Wire.read();
  return true;
}

bool readAcceleration(int16_t &ax, int16_t &ay, int16_t &az) {
  Wire.beginTransmission(MPU_ADDR);
  Wire.write(0x3B); // ACCEL_XOUT_H
  if (Wire.endTransmission(false) != 0) return false;
  if (Wire.requestFrom(MPU_ADDR, (uint8_t)6) != 6) return false;

  ax = (int16_t)(((uint16_t)Wire.read() << 8) | (uint16_t)Wire.read());
  ay = (int16_t)(((uint16_t)Wire.read() << 8) | (uint16_t)Wire.read());
  az = (int16_t)(((uint16_t)Wire.read() << 8) | (uint16_t)Wire.read());
  return true;
}

void fatalError(const char *message) {
  Serial.print("ERROR,");
  Serial.println(message);
  while (true) delay(1000);
}

void setup() {
  Serial.begin(115200);
  delay(800);

  Wire.begin(SDA_PIN, SCL_PIN);
  Wire.setClock(100000); // conservative I2C speed for module testing

  uint8_t whoAmI = 0;
  if (!readRegister(0x75, whoAmI)) {
    fatalError("MPU6050_NOT_FOUND");
  }
  if (whoAmI != 0x68) {
    Serial.print("ERROR,UNEXPECTED_WHO_AM_I,");
    Serial.println(whoAmI, HEX);
    while (true) delay(1000);
  }

  if (!writeRegister(0x6B, 0x00)) {
    fatalError("MPU6050_WAKE_FAILED");
  }
  delay(100);

  int16_t ax, ay, az;
  if (!readAcceleration(ax, ay, az)) {
    fatalError("MPU6050_READ_FAILED");
  }

  Serial.println("JARVIS_MPU6050_READY");
}

void loop() {
  static uint32_t lastReport = 0;
  const uint32_t now = millis();
  if (now - lastReport < REPORT_INTERVAL_MS) return;
  lastReport = now;

  int16_t ax, ay, az;
  if (!readAcceleration(ax, ay, az)) {
    Serial.println("ERROR,I2C_READ");
    return;
  }

  // Angles calculated from accelerometer readings (degrees).
  const float xTilt = atan2f((float)ay, (float)az) * 57.2957795f;
  const float yTilt = atan2f(-(float)ax,
      sqrtf((float)ay * (float)ay + (float)az * (float)az)) * 57.2957795f;

  // Exact format expected by the Android test APK.
  Serial.print("TILT,");
  Serial.print(xTilt, 2);
  Serial.print(",");
  Serial.println(yTilt, 2);
}
