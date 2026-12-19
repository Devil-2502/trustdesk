package com.trustdesk.api.config;

import org.hibernate.Session;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.trustdesk.api.tenant.TenantContext;
import com.trustdesk.api.tenant.TenantScopedEntity;

import jakarta.persistence.EntityManagerFactory;

/**
 * Bật tenant filter cho MỌI transaction mới, kể cả transaction mà Spring Data tự mở
 * cho các method của repository. Lập trình viên không thể quên lọc theo tenant.
 *
 * Request chưa đăng nhập (register, login) không có tenant nên filter không bật;
 * các bảng thuộc tenant cũng không được truy cập ở những endpoint đó.
 */
public class TenantAwareTransactionManager extends JpaTransactionManager {

    public TenantAwareTransactionManager(EntityManagerFactory entityManagerFactory) {
        super(entityManagerFactory);
    }

    @Override
    protected void doBegin(Object transaction, TransactionDefinition definition) {
        super.doBegin(transaction, definition);
        TenantContext.currentTenantId().ifPresent(tenantId -> {
            var holder = (EntityManagerHolder) TransactionSynchronizationManager.getResource(obtainEntityManagerFactory());
            if (holder != null) {
                holder.getEntityManager()
                    .unwrap(Session.class)
                    .enableFilter(TenantScopedEntity.TENANT_FILTER)
                    .setParameter(TenantScopedEntity.TENANT_PARAM, tenantId);
            }
        });
    }
}
