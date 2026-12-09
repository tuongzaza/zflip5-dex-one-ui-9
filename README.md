# OpenCover Rotation / Desktop cho Galaxy Z Flip5

Bản tùy chỉnh từ [OpenCover 0.2](https://github.com/Shmubbier/OpenCover/releases/tag/v0.2), hỗ trợ màn hình ngoài Z Flip5 và desktop qua màn hình kết nối.

**[Tải APK 0.2.14](https://github.com/tuongzaza/zflip5-dex-one-ui-9/releases/download/v0.2.14/OpenCover-0.2.14.apk)** · **[Hướng dẫn cài đặt tiếng Việt](docs/CAI_DAT.md)** · [Các bản phát hành](https://github.com/tuongzaza/zflip5-dex-one-ui-9/releases)

Mã nguồn hiện tại là **0.2.27**.

## Tính năng

- Launcher trên màn hình gập, xoay màn hình và thanh điều hướng theo nội dung.
- **Launcher độc lập** mở ứng dụng trực tiếp trên màn hình ngoài qua MultiStar. Vuốt lên từ Trang chủ để tìm ứng dụng đã thêm. Vuốt xuống để mở Cài đặt nhanh và trình phát.
- Vuốt trái trên lưới ứng dụng để mở Thông báo. Vuốt lên rồi giữ thanh điều hướng để mở Đa nhiệm trên màn hình ngoài.
- AOD dùng giao diện Samsung theo mặc định. Có thể chọn giao diện OpenCover trong **Lock screen & AOD → Giao diện AOD**.
- Desktop trên màn hình USB-C: ứng dụng chạy trong cửa sổ, có taskbar và các nút thu nhỏ, phóng to/khôi phục, chia vùng và đóng đi theo từng cửa sổ.
- Mở **OpenCover Desk** trong Cài đặt để lưu hồ sơ màn hình, mở Desk khi cắm màn hình, chọn ứng dụng cần đổi cỡ và phát qua Wi‑Fi bằng mã sáu số. Bánh răng trên thanh tác vụ mở cài đặt ngay trong Desk.
- Rê chuột vào `▥` để mở sơ đồ chia đôi/chia ba; bấm vùng để đặt app vào đó, hoặc `↻` để tự sắp xếp 2–3 app đang mở. Nền cụm nút khớp màu thanh tiêu đề. Xem [hướng dẫn cửa sổ](docs/window-layout.md).
- Dùng điện thoại bình thường hoặc làm bàn di chuột qua mục **Chế độ điện thoại** trong truy cập nhanh. Có nút làm đen màn hình điện thoại khi vẫn dùng desktop; chạm để hiện lại.
- Đổi hình nền OpenCover trên điện thoại và desktop riêng qua mục **Hình nền**.
- Chuột USB/Bluetooth được nhận lại khi kết nối; desktop phục hồi khi helper/Shizuku sẵn sàng trở lại. Xem [ghi chú kiểm tra](docs/bluetooth-mouse.md).
- Con trỏ từ chuột USB, bàn di chuột điện thoại và TwinDesk; [bản vá TwinDesk Linux](tools/twindesk/README.md) đi kèm.
- Mirror có thể chọn một desktop đang tồn tại; nguồn hình và tọa độ điều khiển dùng cùng display.

## Tương thích

APK yêu cầu **Android 14 trở lên** và dùng API riêng của Samsung cho một số tính năng cover và desktop. Desk dùng dịch vụ OpenCover khởi động qua Gỡ lỗi không dây hoặc qua USB. Bản cũ dùng Shizuku vẫn có thể kết nối. Với màn hình và TV, Desk cần Android nhận thiết bị là màn hình trình chiếu. Chế độ trình duyệt chạy qua Wi-Fi và có thể tạo phiên Desk riêng khi không cắm màn hình.

Launcher độc lập bật mặc định. Chọn ứng dụng trong **Good Lock → MultiStar → I ♡ Galaxy Foldable → Launcher Widget**. Muốn dùng lại cách mở qua Shizuku, tắt **Launcher độc lập** trong Cài đặt OpenCover. One UI vẫn quyết định những màn hình hệ thống được mở khi máy gập.

Phóng to cửa sổ không bảo đảm ứng dụng chuyển sang giao diện tablet: Cài đặt Samsung và YouTube vẫn dùng bố cục điện thoại trên máy thử. Bản này không giả model thiết bị và không yêu cầu root.

Với bàn phím Bluetooth, chọn **Samsung Keyboard** làm mặc định. Gboard đã tái hiện lỗi giữ chữ đến khi bấm Windows trên máy thử; Samsung Keyboard nhập ngay sau khi mở lại ô tìm kiếm. Xem [cách thiết lập](docs/CAI_DAT.md#7-bàn-phím-bluetooth). Đây là cài đặt hệ thống trên từng điện thoại; APK không tự đổi hoặc gỡ bàn phím.

## Build từ mã nguồn

Dùng **JDK 21**, Android SDK Platform **36**, Build Tools **36.0.0**. Gradle Wrapper **8.14.3**, AGP **8.13.0**, Kotlin/Compose plugin **2.2.20** đã được cố định trong repo.

Linux/macOS:

```sh
cd OpenCover-0.2
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease
```

Windows PowerShell:

```powershell
cd OpenCover-0.2
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease
```

Đặt SDK qua `ANDROID_HOME` hoặc `local.properties` (`sdk.dir=...`, không commit). APK debug ở `app/build/outputs/apk/debug/app-debug.apk`. Bản release chưa ký ở `app/build/outputs/apk/release/app-release-unsigned.apk` nếu chưa cấu hình khóa. Xem [hướng dẫn ký](docs/BUILD.md).

GitHub Actions build và chạy kiểm thử Android/TwinDesk trên mỗi push hoặc pull request. Artifact CI là APK debug với khóa CI, không phải khóa của bản Releases; dùng APK trong Releases để cài và cập nhật bình thường.

## Tài liệu kỹ thuật

- [Chế độ điện thoại và bàn di chuột](OpenCover-0.2/docs/phone-modes.md)
- [Mirror desktop](OpenCover-0.2/docs/desktop-mirror.md)
- [Hình nền và điều hướng](OpenCover-0.2/docs/wallpaper-navigation.md)
- [Hướng dẫn gốc](OpenCover-0.2/docs/SETUP.md)

Package: `dev.opencover.globalrotation`. Giấy phép [GPL-3.0](OpenCover-0.2/LICENSE); ghi nhận tác giả và giấy phép upstream được giữ trong thư mục nguồn.
