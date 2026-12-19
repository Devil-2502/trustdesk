/**
 * Định nghĩa Hibernate filter dùng chung cho mọi entity thuộc tenant.
 * Đặt ở package-info để chỉ khai báo một lần cho cả ứng dụng.
 */
@FilterDef(
    name = TenantScopedEntity.TENANT_FILTER,
    parameters = @ParamDef(name = TenantScopedEntity.TENANT_PARAM, type = Long.class),
    defaultCondition = "tenant_id = :" + TenantScopedEntity.TENANT_PARAM)
package com.trustdesk.api.tenant;

import org.hibernate.annotations.FilterDef;
import org.hibernate.annotations.ParamDef;
