<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0">
<title>JARVIS MPU6050</title>
<style>
* { box-sizing: border-box; }
body {
    margin: 0; min-height: 100vh; overflow: hidden;
    background: radial-gradient(circle at center, #12304c, #071426 75%);
    color: #fff; font-family: Arial, sans-serif;
}
.container {
    min-height: 100vh; display: flex; flex-direction: column;
    align-items: center; justify-content: space-around; padding: 20px 12px;
}
.header { text-align: center; }
.header h1 {
    margin: 0; color: #38d9ff; letter-spacing: 5px; font-size: 27px;
    text-shadow: 0 0 15px #00cfff;
}
.header p { color: #82b9d5; font-size: 11px; letter-spacing: 3px; }
.scene {
    width: 100%; height: 340px; display: flex;
    justify-content: center; align-items: center; perspective: 900px;
}
.robot {
    width: 220px; height: 260px; position: relative;
    transform-style: preserve-3d; transform: rotateX(0deg) rotateY(0deg);
    transition: transform 100ms linear;
}
.head {
    position: absolute; width: 190px; height: 160px; left: 15px; top: 15px;
    border-radius: 45px 45px 38px 38px;
    background: linear-gradient(145deg, #b7eaff, #315a7a 45%, #10283d);
    border: 3px solid #64dfff;
    box-shadow: 0 0 18px #00cfff, inset 0 0 20px #b5edff;
}
.face {
    position: absolute; left: 13px; right: 13px; top: 35px; height: 82px;
    border-radius: 25px; background: #061725; border: 2px solid #258db9;
    box-shadow: inset 0 0 20px #00101c;
    display: flex; justify-content: center; align-items: center; gap: 25px;
}
.eye {
    width: 39px; height: 25px; border-radius: 50%;
    background: #20dfff; box-shadow: 0 0 15px #00cfff;
    animation: blink 4s infinite;
}
@keyframes blink {
    0%, 44%, 48%, 100% { transform: scaleY(1); }
    46% { transform: scaleY(0.08); }
}
.ear {
    position: absolute; width: 19px; height: 65px; top: 55px;
    background: linear-gradient(90deg, #173a55, #70dfff);
    border: 2px solid #65dfff; border-radius: 8px;
}
.ear.left { left: -20px; }
.ear.right { right: -20px; }
.mouth {
    position: absolute; width: 55px; height: 5px; left: 67px; bottom: 15px;
    border-radius: 10px; background: #35dfff; box-shadow: 0 0 10px #00cfff;
}
.neck {
    position: absolute; top: 173px; left: 85px; width: 50px; height: 25px;
    background: linear-gradient(90deg, #173b55, #70dfff, #173b55);
    border-radius: 8px;
}
.body {
    position: absolute; top: 194px; left: 35px; width: 150px; height: 65px;
    border-radius: 25px 25px 15px 15px;
    background: linear-gradient(145deg, #9bdfff, #163c59);
    border: 2px solid #48cfff; box-shadow: 0 0 15px #008fc9;
}
.core {
    position: absolute; width: 35px; height: 35px; top: 12px; left: 55px;
    border-radius: 50%; background: #00dfff; box-shadow: 0 0 20px #00dfff;
    animation: pulse 1.5s infinite alternate;
}
@keyframes pulse {
    from { opacity: 0.5; transform: scale(0.8); }
    to { opacity: 1; transform: scale(1.1); }
}
.status {
    width: 90%; max-width: 350px; padding: 18px; text-align: center;
    border: 1px solid #176b91; border-radius: 15px;
    background: rgba(0, 20, 38, 0.75); box-shadow: 0 0 15px #003c61;
}
.status h3 { margin: 0 0 10px; color: #38d9ff; letter-spacing: 2px; }
.status p { margin: 6px; color: #b8eaff; font-size: 14px; }
.footer { color: #578eae; font-size: 10px; letter-spacing: 2px; }
</style>
</head>
<body>
<div class="container">
    <div class="header">
        <h1>JARVIS</h1>
        <p>MPU6050 MOTION SYSTEM</p>
    </div>

    <div class="scene">
        <div class="robot" id="robot">
            <div class="head">
                <div class="ear left"></div>
                <div class="ear right"></div>
                <div class="face">
                    <div class="eye"></div>
                    <div class="eye"></div>
                </div>
                <div class="mouth"></div>
            </div>
            <div class="neck"></div>
            <div class="body"><div class="core"></div></div>
        </div>
    </div>

    <div class="status">
        <h3>LIVE SENSOR DATA</h3>
        <p id="connection">Waiting for ESP32-C3...</p>
        <p id="tiltX">X Axis: 0.0°</p>
        <p id="tiltY">Y Axis: 0.0°</p>
    </div>

    <div class="footer">JARVIS • ROBOTIC SYSTEM</div>
</div>

<script>
window.setRobotTilt = function(x, y) {
    const robot = document.getElementById("robot");

    document.getElementById("tiltX").textContent =
        "X Axis: " + Number(x).toFixed(1) + "°";
    document.getElementById("tiltY").textContent =
        "Y Axis: " + Number(y).toFixed(1) + "°";
    document.getElementById("connection").textContent =
        "ESP32-C3 CONNECTED";

    const rotateX = Math.max(-45, Math.min(45, Number(y)));
    const rotateY = Math.max(-45, Math.min(45, Number(x)));

    robot.style.transform =
        "rotateX(" + rotateX + "deg) rotateY(" + rotateY + "deg)";
};
</script>
</body>
</html>
