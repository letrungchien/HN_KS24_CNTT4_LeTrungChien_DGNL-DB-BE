package vn.rikkei.cinemabox;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import vn.rikkei.cinemabox.booking.Booking;
import vn.rikkei.cinemabox.booking.BookingRepository;
import vn.rikkei.cinemabox.showtime.Showtime;
import vn.rikkei.cinemabox.showtime.ShowtimeRepository;

@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class BookingIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ShowtimeRepository showtimeRepository;

    @Autowired
    private BookingRepository bookingRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void datVeThanhCong_khachStandardVaKhachGold() throws Exception {
        // Khách 2 (STANDARD), Suất 9 (giá 80.000, 100 ghế trống)
        String bodyStandard = """
                { "customerId": 2, "showtimeId": 9, "quantity": 2 }
                """;
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bodyStandard))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.customerId").value(2))
                .andExpect(jsonPath("$.showtimeId").value(9))
                .andExpect(jsonPath("$.quantity").value(2))
                .andExpect(jsonPath("$.totalAmount").value(160000))
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.paymentRef").isNotEmpty());

        Showtime s9 = showtimeRepository.findById(9L).orElseThrow();
        assertEquals(98, s9.getAvailableSeats());

        // Khách 1 (GOLD - giảm 10%), Suất 9 (giá 80.000 * 3 * 90% = 216.000)
        String bodyGold = """
                { "customerId": 1, "showtimeId": 9, "quantity": 3 }
                """;
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bodyGold))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalAmount").value(216000))
                .andExpect(jsonPath("$.status").value("CONFIRMED"));

        s9 = showtimeRepository.findById(9L).orElseThrow();
        assertEquals(95, s9.getAvailableSeats());
    }

    @Test
    void datVeThatBai_khiKhongDuGhe_khongThayDoiDuLieu() throws Exception {
        // Suất 7 có 8 ghế trống
        long countBefore = bookingRepository.count();
        String body = """
                { "customerId": 2, "showtimeId": 7, "quantity": 9 }
                """;
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("NOT_ENOUGH_SEATS"));

        Showtime s7 = showtimeRepository.findById(7L).orElseThrow();
        assertEquals(8, s7.getAvailableSeats());
        assertEquals(countBefore, bookingRepository.count());
    }

    @Test
    void thanhToanBiTuChoi_hoanTacSoGheVaKhongLuuVe() throws Exception {
        // Suất 11 có giá 130.000, 25 ghế trống.
        // Khách 2 (STANDARD) đặt 8 vé -> 8 * 130.000 = 1.040.000 > 1.000.000 -> FakePaymentGateway từ chối
        Showtime before = showtimeRepository.findById(11L).orElseThrow();
        int seatsBefore = before.getAvailableSeats();
        long bookingsBefore = bookingRepository.count();

        String body = """
                { "customerId": 2, "showtimeId": 11, "quantity": 8 }
                """;
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isPaymentRequired())
                .andExpect(jsonPath("$.status").value(402))
                .andExpect(jsonPath("$.error").value("PAYMENT_FAILED"));

        Showtime after = showtimeRepository.findById(11L).orElseThrow();
        assertEquals(seatsBefore, after.getAvailableSeats(), "Số ghế phải được hoàn tác về ban đầu");
        assertEquals(bookingsBefore, bookingRepository.count(), "Không được lưu thêm vé CONFIRMED khi thanh toán lỗi");
    }

    @Test
    void huyVeThanhCong_vaLoiKhiHuyLaiHoacKhongTonTai() throws Exception {
        // Vé id=1 đang CONFIRMED, quantity=2, showtimeId=1 (35 ghế trống)
        mvc.perform(post("/api/bookings/1/cancel"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        Showtime s1 = showtimeRepository.findById(1L).orElseThrow();
        assertEquals(37, s1.getAvailableSeats());

        // Huỷ lại vé đã CANCELLED -> 409 INVALID_STATE
        mvc.perform(post("/api/bookings/1/cancel"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("INVALID_STATE"));

        // Huỷ vé không tồn tại -> 404 NOT_FOUND
        mvc.perform(post("/api/bookings/9999/cancel"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));
    }

    @Test
    void datVeDongThoi_nhieuLuongCungDatMotSuatChieu_khongBanVuotGhe() throws Exception {
        // Suất 7 có 8 ghế trống, giá 90.000.
        // Cho 10 luồng cùng đặt mỗi luồng 2 vé (tổng cầu = 20 ghế).
        // Chỉ đúng 4 luồng thành công (201) = 8 ghế, 6 luồng bị từ chối (409 NOT_ENOUGH_SEATS).
        int threads = 10;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Integer> statuses = Collections.synchronizedList(new ArrayList<>());

        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            futures.add(executor.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    MvcResult res = mvc.perform(post("/api/bookings")
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("""
                                            { "customerId": 2, "showtimeId": 7, "quantity": 2 }
                                            """))
                            .andReturn();
                    statuses.add(res.getResponse().getStatus());
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }));
        }

        ready.await();
        start.countDown();
        for (Future<?> f : futures) {
            f.get();
        }
        executor.shutdown();

        long count201 = statuses.stream().filter(s -> s == 201).count();
        long count409 = statuses.stream().filter(s -> s == 409).count();

        assertEquals(4, count201, "Phải có đúng 4 request đặt thành công 8 ghế");
        assertEquals(6, count409, "Phải có đúng 6 request bị từ chối 409 do hết ghế");

        Showtime s7 = showtimeRepository.findById(7L).orElseThrow();
        assertEquals(0, s7.getAvailableSeats(), "Số ghế còn lại phải bằng 0, không âm");
    }

    @Test
    void datVeDongThoi_lanRequestThanhToanLoi_duLieuVaMaTraVeVanDung() throws Exception {
        // Suất 11 có 25 ghế trống, giá 130.000.
        // Gửi đồng thời:
        // - 4 request đặt 9 vé bởi khách 2 (STANDARD): 9 * 130.000 = 1.170.000 > 1.000.000 -> 402 PAYMENT_FAILED
        // - 5 request đặt 5 vé bởi khách 2 (STANDARD): 5 * 130.000 = 650.000 <= 1.000.000 -> 201 CREATED (tổng 25 ghế)
        int failThreads = 4;
        int okThreads = 5;
        int totalThreads = failThreads + okThreads;

        long initialConfirmedSeats = bookingRepository.findAll().stream()
                .filter(b -> b.getShowtime().getId().equals(11L) && "CONFIRMED".equals(b.getStatus()))
                .mapToInt(Booking::getQuantity)
                .sum();

        ExecutorService executor = Executors.newFixedThreadPool(totalThreads);
        CountDownLatch ready = new CountDownLatch(totalThreads);
        CountDownLatch start = new CountDownLatch(1);
        List<Integer> failGroupStatuses = Collections.synchronizedList(new ArrayList<>());
        List<Integer> okGroupStatuses = Collections.synchronizedList(new ArrayList<>());

        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < failThreads; i++) {
            futures.add(executor.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    MvcResult res = mvc.perform(post("/api/bookings")
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("""
                                            { "customerId": 2, "showtimeId": 11, "quantity": 9 }
                                            """))
                            .andReturn();
                    failGroupStatuses.add(res.getResponse().getStatus());
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }));
        }

        for (int i = 0; i < okThreads; i++) {
            futures.add(executor.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    MvcResult res = mvc.perform(post("/api/bookings")
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("""
                                            { "customerId": 2, "showtimeId": 11, "quantity": 5 }
                                            """))
                            .andReturn();
                    okGroupStatuses.add(res.getResponse().getStatus());
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }));
        }

        ready.await();
        start.countDown();
        for (Future<?> f : futures) {
            f.get();
        }
        executor.shutdown();

        long count201 = okGroupStatuses.stream().filter(s -> s == 201).count();
        assertEquals(5, count201, "Tất cả 5 request hợp lệ (5x5=25 ghế) phải đặt thành công vì các request lỗi thanh toán đã hoàn tác ghế");

        // Các request đặt 9 vé có thể bị 402 (nếu chạy khi còn >=9 ghế) hoặc 409 (nếu chạy sau khi đã bán hết ghế)
        for (int st : failGroupStatuses) {
            org.junit.jupiter.api.Assertions.assertTrue(st == 402 || st == 409, "Mã trả về phải là 402 hoặc 409, thực tế: " + st);
        }

        Showtime s11 = showtimeRepository.findById(11L).orElseThrow();
        assertEquals(0, s11.getAvailableSeats(), "25 ghế ban đầu phải bán hết đúng 25 ghế");

        List<Booking> confirmedBookings = bookingRepository.findAll().stream()
                .filter(b -> b.getShowtime().getId().equals(11L) && "CONFIRMED".equals(b.getStatus()))
                .toList();
        long finalConfirmedSeats = confirmedBookings.stream().mapToInt(Booking::getQuantity).sum();
        assertEquals(25, finalConfirmedSeats - initialConfirmedSeats, "Tổng số vé CONFIRMED bán thêm phải khớp số ghế đã trừ");
        for (Booking b : confirmedBookings) {
            assertNotNull(b.getPaymentRef(), "Mọi vé CONFIRMED đều phải có payment_ref");
        }
    }

    @Test
    void kiemTraEndpointShowtimeVaCustomer() throws Exception {
        mvc.perform(get("/api/showtimes/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.movieTitle").value("Biệt Đội Sấm Sét"))
                .andExpect(jsonPath("$.roomName").value("Phòng IMAX"))
                .andExpect(jsonPath("$.price").value(120000))
                .andExpect(jsonPath("$.availableSeats").value(35));

        mvc.perform(get("/api/customers?page=0&size=5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(5))
                .andExpect(jsonPath("$.totalElements").value(8))
                .andExpect(jsonPath("$.totalPages").value(2));
    }
}

