# Báo pin đầy (Android)

Ứng dụng chạy trên điện thoại, theo dõi mức pin khi đang sạc và báo bằng âm thanh báo thức, rung và thông báo khi pin đạt ngưỡng bạn đặt (mặc định 100%).

## Giới hạn

Ứng dụng **không điều khiển được nguồn sạc**. Android không cho app thường cắt điện sạc. App chỉ báo để bạn rút sạc.

## Tính năng

- Nhập ngưỡng báo từ 5 đến 100%.
- Chạy nền bằng dịch vụ foreground, có thông báo thường trực hiển thị % pin.
- Khi đang sạc và pin đạt ngưỡng: âm báo alarm, rung và thông báo "Pin đã đầy".
- Mỗi lần cắm sạc chỉ báo một lần; rút sạc rồi cắm lại sẽ báo lại.
- Không cần Wi-Fi, không cần ổ cắm, không cần quyền root.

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

Cách 1 — Android Studio:
1. Mở thư mục dự án, đợi Gradle sync xong.
2. Chọn **Build → Build APK(s)**.
3. APK nằm tại `app/build/outputs/apk/debug/app-debug.apk`.

Cách 2 — dòng lệnh (cần JDK 17 và Android SDK, đặt `ANDROID_HOME`):
```
gradle assembleDebug
```

Cài APK: bật "Cài đặt ứng dụng không rõ nguồn gốc" rồi mở file APK.

Yêu cầu: Android 8.0 (API 26) trở lên.
