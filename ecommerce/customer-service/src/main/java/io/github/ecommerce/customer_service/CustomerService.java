package io.github.ecommerce.customer_service;

import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class CustomerService {
    private final CustomerProfileRepository profiles;
    private final CustomerAddressRepository addresses;
    private final JdbcTemplate jdbc;

    CustomerService(CustomerProfileRepository profiles, CustomerAddressRepository addresses, JdbcTemplate jdbc) {
        this.profiles = profiles;
        this.addresses = addresses;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    CustomerProfile profile(String subject) {
        return profiles.findById(subject).orElseThrow(() -> notFound("Perfil comercial"));
    }

    @Transactional
    CustomerProfile saveProfile(String subject, CustomerController.ProfileRequest request) {
        lock(subject);
        var profile = profiles.findById(subject).orElseGet(() -> new CustomerProfile(subject));
        profile.update(request);
        return profiles.save(profile);
    }

    @Transactional(readOnly = true)
    Page<CustomerAddress> list(String subject, int page, int size) {
        profile(subject);
        if (page < 0 || size < 1 || size > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Paginacao invalida");
        }
        return addresses.findBySubjectAndActiveTrue(subject, PageRequest.of(page, size, Sort.by("id")));
    }

    @Transactional(readOnly = true)
    CustomerAddress address(String subject, UUID id) {
        return addresses.findByIdAndSubject(id, subject).filter(a -> a.active)
            .orElseThrow(() -> notFound("Endereco"));
    }

    @Transactional
    CustomerAddress add(String subject, CustomerController.AddressRequest request) {
        lock(subject);
        profile(subject);
        var address = new CustomerAddress(subject);
        address.update(request);
        return addresses.save(address);
    }

    @Transactional
    CustomerAddress update(String subject, UUID id, CustomerController.AddressRequest request) {
        lock(subject);
        var address = address(subject, id);
        address.update(request);
        return addresses.save(address);
    }

    @Transactional
    void archive(String subject, UUID id) {
        lock(subject);
        var address = addresses.findByIdAndSubject(id, subject).orElseThrow(() -> notFound("Endereco"));
        if (address.active) address.archive();
    }

    private void lock(String subject) {
        jdbc.query("select pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> null, "customer:" + subject);
    }

    private ResponseStatusException notFound(String resource) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, resource + " nao encontrado");
    }
}
