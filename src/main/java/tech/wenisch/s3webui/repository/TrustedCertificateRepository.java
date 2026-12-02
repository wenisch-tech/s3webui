package tech.wenisch.s3webui.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import tech.wenisch.s3webui.entity.TrustedCertificate;

import java.util.List;

public interface TrustedCertificateRepository extends JpaRepository<TrustedCertificate, Long> {

    List<TrustedCertificate> findAllByOrderByIdAsc();
}
