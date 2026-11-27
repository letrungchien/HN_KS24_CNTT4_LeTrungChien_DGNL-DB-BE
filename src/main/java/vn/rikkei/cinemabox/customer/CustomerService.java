package vn.rikkei.cinemabox.customer;

import org.springframework.stereotype.Service;
import vn.rikkei.cinemabox.common.ResourceNotFoundException;

import java.util.List;

@Service

public class CustomerService {
    private final  CustomerRepository customerRepository ;
        public CustomerService(CustomerRepository customerRepository){
            this.customerRepository =customerRepository;
        }
        public Customer  add(Customer customer){
          return   customerRepository.save(customer);
        }

        public List<Customer> get(){
            return customerRepository.findAll();
        }
}
