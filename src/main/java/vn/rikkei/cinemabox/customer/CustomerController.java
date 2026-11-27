package vn.rikkei.cinemabox.customer;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

        import java.util.List;

@RestController
@RequestMapping("/api/customer")
public class CustomerController {
    private  final CustomerService customerService;

    private CustomerController(CustomerService customerService){
        this.customerService =customerService;
    }

    @PostMapping
    public ResponseEntity<Customer> add(@RequestBody Customer customer){
        return ResponseEntity.ok(customerService.add(customer));
    }
    @GetMapping
    public ResponseEntity<List<Customer>> get(){
        return ResponseEntity.ok(customerService.get());
    }
}
