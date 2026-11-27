# Bài làm CinemaBox – Database + Backend

Họ tên:
Mã sinh viên:
Lớp:

## Pha 1 (không dùng AI)

Tự đánh dấu phần đã xong trước mốc 1 (chỉ để GV tham khảo, không thay cho kết quả chấm):

- [x] I1  - [x] I2  - [x] I3  - [ ] Endpoint GET /api/showtimes/{id}
- [ ] F1  - [ ] F2  - [ ] F3  - [ ] API khách hàng (tạo, xem, danh sách, validate, lỗi)

Ghi chú (nếu có): Hoàn thiện nốt phần còn lại của Mục 4.1.4, 4.2 và toàn bộ Mục 4.3 trong Pha 2.

## Pha 2 (được dùng AI)

### Cách bạn chống bán vượt số ghế khi nhiều người đặt cùng lúc

Em sử dụng cơ chế **khóa bi quan (Pessimistic Write Lock)** thông qua `@Lock(LockModeType.PESSIMISTIC_WRITE)` trên phương thức `ShowtimeRepository.findByIdForUpdate(id)` kết hợp với `@Transactional` ở `BookingService` và ràng buộc `CHECK (available_seats >= 0)` trực tiếp trong bảng `showtimes` (`schema.sql`). Khi nhiều request cùng đặt vé cho một suất chiếu tại cùng một thời điểm, cơ sở dữ liệu sẽ thực thi `SELECT ... FOR UPDATE` để khóa dòng suất chiếu đó lại, buộc các giao dịch đến sau phải xếp hàng chờ giao dịch trước commit hoặc rollback xong mới được đọc số ghế `available_seats` mới nhất và kiểm tra điều kiện `available_seats >= quantity`. Nhờ vậy, không bao giờ xảy ra tình trạng hai luồng cùng đọc một số ghế cũ rồi trừ vượt quá số ghế còn trống (race condition / lost update). Em đã kiểm chứng bằng hai bài test đa luồng (`ExecutorService` + `CountDownLatch`) trong `BookingIntegrationTest`: khi 10 luồng cùng tranh 8 ghế (mỗi luồng đặt 2 ghế) thì đúng 4 luồng trả về `201 CREATED`, 6 luồng trả về `409 NOT_ENOUGH_SEATS`, và số ghế còn lại bằng `0`.

### Cách bạn hoàn tác khi thanh toán lỗi

Phương thức `BookingService.create(...)` được đặt trong một giao dịch duy nhất bằng `@Transactional`. Khi cổng thanh toán từ chối giao dịch (tổng tiền > 1.000.000 đồng) và ném ra ngoại lệ `PaymentFailedException` (kế thừa `RuntimeException`), Spring Transaction Manager tự động đánh dấu giao dịch hiện tại là rollback-only và hoàn tác (rollback) mọi thay đổi dữ liệu đã thực hiện trong giao dịch đó: số ghế `available_seats` của suất chiếu được khôi phục nguyên vẹn về giá trị trước khi đặt và không có bản ghi `Booking` trạng thái `CONFIRMED` nào được lưu vào cơ sở dữ liệu. Sau khi rollback, `GlobalExceptionHandler` bắt `PaymentFailedException` và trả về HTTP `402 PAYMENT_REQUIRED` với mã lỗi `PAYMENT_FAILED`.

### Test bạn đã viết (tên lớp, tên test, mỗi test kiểm tra điều gì)

Lớp test: `vn.rikkei.cinemabox.BookingIntegrationTest` (sử dụng JUnit 5, `@SpringBootTest`, `@AutoConfigureMockMvc`):

1. `datVeThanhCong_khachStandardVaKhachGold`: Kiểm tra đặt vé hợp lệ trả về `201 CREATED`, trừ đúng số ghế `available_seats`, tính đúng `totalAmount` cho khách hạng `STANDARD` (100% giá vé) và khách hạng `GOLD` (giảm 10%), sinh mã giao dịch `paymentRef` và trạng thái `CONFIRMED`.
2. `datVeThatBai_khiKhongDuGhe_khongThayDoiDuLieu`: Kiểm tra khi đặt số lượng vé vượt quá `available_seats` của suất chiếu thì trả về `409 NOT_ENOUGH_SEATS`, đồng thời số ghế của suất chiếu và tổng số vé trong DB không thay đổi.
3. `thanhToanBiTuChoi_hoanTacSoGheVaKhongLuuVe`: Kiểm tra khi tổng tiền vượt 1.000.000 đồng khiến `FakePaymentGateway` ném `PaymentFailedException` thì API trả về `402 PAYMENT_FAILED`, giao dịch được rollback hoàn toàn (số ghế giữ nguyên như ban đầu và không có bản ghi `CONFIRMED` mới nào được lưu).
4. `huyVeThanhCong_vaLoiKhiHuyLaiHoacKhongTonTai`: Kiểm tra API nâng cao `POST /api/bookings/{id}/cancel`: huỷ vé `CONFIRMED` trả về `200 OK` với `status = CANCELLED` và cộng trả lại ghế cho suất chiếu; gọi huỷ lại vé đã `CANCELLED` trả về `409 INVALID_STATE`; huỷ vé không tồn tại trả về `404 NOT_FOUND`.
5. `datVeDongThoi_nhieuLuongCungDatMotSuatChieu_khongBanVuotGhe`: Kiểm tra đồng thời 10 luồng cùng đặt 2 vé vào suất chiếu chỉ còn 8 ghế trống; chứng minh không bán vượt ghế (đúng 4 request trả về `201`, 6 request trả về `409`, số ghế còn lại bằng `0`).
6. `datVeDongThoi_lanRequestThanhToanLoi_duLieuVaMaTraVeVanDung`: Kiểm tra đồng thời 9 luồng cùng đặt vào suất chiếu có 25 ghế trống, gồm 4 luồng bị lỗi thanh toán (> 1.000.000đ) và 5 luồng hợp lệ (mỗi luồng 5 ghế = tổng 25 ghế); chứng minh các luồng lỗi thanh toán hoàn tác ghế đầy đủ để cả 5 luồng hợp lệ đều đặt thành công (`201`), tổng ghế bán thêm khớp với số ghế giảm và mọi vé `CONFIRMED` đều có `payment_ref`.
7. `kiemTraEndpointShowtimeVaCustomer`: Kiểm tra thêm hoạt động của endpoint `GET /api/showtimes/{id}` và phân trang `GET /api/customers`.

### Nhật ký dùng AI

| # | Bạn hỏi AI điều gì | AI gợi ý gì | Bạn giữ / sửa / bỏ, vì sao |
|---|---|---|---|
| 1 | Cách chống bán vượt số ghế (`available_seats`) trong Spring Data JPA + H2 khi có nhiều request đặt vé đồng thời và gọi cổng thanh toán mất 80ms? | AI gợi ý 3 cách: (1) Dùng `synchronized` trong Java, (2) Dùng Optimistic Lock (`@Version`), (3) Dùng Pessimistic Write Lock (`@Lock(LockModeType.PESSIMISTIC_WRITE)`) trên câu truy vấn lấy `Showtime`, hoặc câu `UPDATE showtimes SET available_seats = available_seats - :qty WHERE id = :id AND available_seats >= :qty`. | **Giữ** phương án `@Lock(LockModeType.PESSIMISTIC_WRITE)` kết hợp với ràng buộc `CHECK (available_seats >= 0)` trong `schema.sql`. **Loại bỏ** Optimistic Lock vì đề yêu cầu *"Khi suất chiếu còn đủ ghế thì request hợp lệ phải đặt được; chỉ từ chối bằng 409 NOT_ENOUGH_SEATS khi thật sự không còn đủ ghế"* — nếu dùng Optimistic Lock mà không retry thì các request đồng thời hợp lệ sẽ bị trượt oan khi xung đột version. **Đã kiểm chứng** bằng test `datVeDongThoi_nhieuLuongCungDatMotSuatChieu_khongBanVuotGhe` với 10 luồng song song: đúng 4 luồng thành công hết 8 ghế, 6 luồng nhận 409. |
| 2 | Cách đảm bảo khi `PaymentGateway.charge()` ném `PaymentFailedException` thì số ghế đã trừ được hoàn tác và trả về đúng mã lỗi HTTP 402 `PAYMENT_FAILED`? | AI gợi ý đặt toàn bộ logic kiểm tra ghế, trừ ghế, gọi `paymentGateway.charge(...)` và lưu `Booking` trong một phương thức `@Transactional` của `BookingService`, đồng thời thêm `@ExceptionHandler(PaymentFailedException.class)` trong `GlobalExceptionHandler` trả về `HttpStatus.PAYMENT_REQUIRED` (402). | **Giữ** thiết kế `@Transactional` và `@ExceptionHandler(PaymentFailedException.class)`. **Sửa/Bổ sung**: gọi `showtimeRepository.saveAndFlush(showtime)` trước khi gọi `paymentGateway.charge(...)` để kiểm chứng thực tế rằng kể cả khi câu lệnh `UPDATE` đã flush xuống H2 trong giao dịch, việc `PaymentFailedException` (là `RuntimeException`) văng ra vẫn kích hoạt rollback toàn bộ về trạng thái ban đầu. **Đã kiểm chứng** bằng hai test `thanhToanBiTuChoi_hoanTacSoGheVaKhongLuuVe` và `datVeDongThoi_lanRequestThanhToanLoi_duLieuVaMaTraVeVanDung` (chạy `mvn test` xanh 100%). |
| 3 | Cách viết câu truy vấn SQL thống kê doanh thu theo mọi phim (`f2_doanh_thu_theo_phim.sql`) kể cả phim chưa bán được vé nào và chỉ tính vé `CONFIRMED`? | AI gợi ý dùng `LEFT JOIN showtimes` và `LEFT JOIN bookings`, đặt điều kiện `b.status = 'CONFIRMED'` ngay trong mệnh đề `ON` của `LEFT JOIN bookings` và dùng `COALESCE(SUM(...), 0)`. | **Giữ** cấu trúc `LEFT JOIN bookings b ON b.showtime_id = s.id AND b.status = 'CONFIRMED'` và `COALESCE(SUM(b.quantity), 0) AS so_ve, COALESCE(SUM(b.total_amount), 0) AS doanh_thu`, `GROUP BY m.id, m.title`. **Loại bỏ** cách đặt `WHERE b.status = 'CONFIRMED'` vì đặt ở `WHERE` sẽ làm mất các dòng phim chưa có vé hoặc chỉ có vé `CANCELLED`. |
| 4 | Cách kiểm tra dữ liệu đầu vào cho API tạo khách hàng (`POST /api/customers`) và trả về `400 VALIDATION_FAILED` hoặc `400 BAD_REQUEST` đúng cấu trúc `ApiError`? | AI gợi ý dùng các annotation Bean Validation (`@NotBlank`, `@Size`, `@Email`, `@Pattern`) trên DTO `CreateCustomerRequest`, kết hợp `@Valid` ở controller và bắt `MethodArgumentNotValidException` trong `GlobalExceptionHandler` để trích xuất danh sách `FieldError` sang `ApiError.FieldViolation`. | **Giữ** cách dùng Bean Validation và `MethodArgumentNotValidException`. **Sửa** biểu thức chính quy trong `@Email(regexp = "^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")` và thêm xử lý `trim()` cho `fullName`, `email` trong `CustomerService`, đồng thời kiểm tra `page < 0 || size < 1 || size > 50` để ném `BadRequestException` trả về `400 BAD_REQUEST` theo đúng yêu cầu Mục 4.2.4. |
