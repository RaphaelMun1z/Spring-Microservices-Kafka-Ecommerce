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
        if (addresses.countBySubjectAndActiveTrue(subject) >= 3) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Mantenha até três endereços ativos por cliente.");
        }
        var address = new CustomerAddress(subject);
        address.update(request);
        applyDefaults(address, request);
        return addresses.save(address);
    }

    @Transactional
    CustomerAddress update(String subject, UUID id, CustomerController.AddressRequest request) {
        lock(subject);
        var address = address(subject, id);
        address.update(request);
        applyDefaults(address, request);
        return addresses.save(address);
    }

    private void applyDefaults(CustomerAddress address, CustomerController.AddressRequest request) {
        boolean shipping = Boolean.TRUE.equals(request.defaultShipping());
        boolean billing = Boolean.TRUE.equals(request.defaultBilling());
        if ((shipping && address.purpose == CustomerAddress.Purpose.BILLING) ||
            (billing && address.purpose == CustomerAddress.Purpose.SHIPPING)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Endereço padrão incompatível com sua finalidade.");
        }
        if (shipping) {
            addresses.findBySubjectAndDefaultShippingTrue(address.subject).filter(previous -> !previous.id.equals(address.id))
                .ifPresent(previous -> previous.defaultShipping = false);
        }
        if (billing) {
            addresses.findBySubjectAndDefaultBillingTrue(address.subject).filter(previous -> !previous.id.equals(address.id))
                .ifPresent(previous -> previous.defaultBilling = false);
        }
        if (shipping || billing) addresses.flush();
        if (request.defaultShipping() != null) address.defaultShipping = shipping;
        if (request.defaultBilling() != null) address.defaultBilling = billing;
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
