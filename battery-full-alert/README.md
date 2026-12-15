# Báo pin đầy (Android)

Ứng dụng theo dõi mức pin khi đang sạc và báo bằng âm thanh, rung và thông báo khi pin đạt ngưỡng bạn đặt (mặc định 100%).

## Giới hạn quan trọng

Ứng dụng thông thường **không thể tự ngắt nguồn sạc** trên Android. Để ngắt tự động cần một trong các cách sau:

- Thiết bị đã root và có module can thiệp sạc (phụ thuộc máy).
- Ổ cắm/ổ điện thông minh (smart plug) có API, ứng dụng gọi lệnh tắt khi pin đầy.

Cách app ngắt sạc: nhập URL điều khiển ổ cắm thông minh có API HTTP nội bộ (ví dụ Shelly Gen1: `http://IP/relay/0?turn=off` và `?turn=on`; Tasmota: `http://IP/cm?cmnd=Power%20off` và `Power%20on`).
- Khi pin đạt ngưỡng đang sạc: app gửi lệnh **tắt** ổ cắm.
- Khi pin xuống thấp hơn ngưỡng 3%: app gửi lệnh **bật** lại.
- Để trống URL: app chỉ báo, không ngắt sạc.
- Điện thoại và ổ cắm phải cùng mạng Wi-Fi. Ổ cắm cần đặt ở chế độ cho phép điều khiển qua mạng nội bộ.

## Tính năng

- Nhập ngưỡng báo từ 1 đến 100%.
- Chạy nền bằng dịch vụ foreground, có thông báo thường trực hiển thị % pin.
- Khi đang sạc và pin đạt ngưỡng: âm báo alarm, rung và thông báo "Pin đã đầy".
- Mỗi lần cắm sạc chỉ báo một lần; rút sạc rồi cắm lại sẽ báo lại.

## Cấu trúc

```
battery-full-alert/
├── settings.gradle
├── build.gradle
├── gradle.properties
└── app/
    ├── build.gradle
    └── src/main/
        ├── AndroidManifest.xml
        ├── java/com/example/batterycutoff/
        │   ├── MainActivity.java
        │   └── BatteryMonitorService.java
        └── res/
            ├── layout/activity_main.xml
            └── values/strings.xml
```

## Cách build APK

Cách 1 — Android Studio (dễ nhất):
1. Mở Android Studio, chọn **Open** và chọn thư mục `E:\battery-full-alert`.
2. Đợi Gradle sync xong.
3. Menu **Build → Build Bundle(s) / APK(s) → Build APK(s)**.
4. APK nằm tại `E:\battery-full-alert\app\build\outputs\apk\debug\app-debug.apk`.

Cách 2 — dòng lệnh (cần JDK 17 và Android SDK, đặt `ANDROID_HOME`):
```
cd E:\battery-full-alert
gradle assembleDebug
```

Cài APK lên điện thoại: bật "Cài đặt ứng dụng không rõ nguồn gốc" rồi mở file APK.

Yêu cầu: Android 8.0 (API 26) trở lên.
