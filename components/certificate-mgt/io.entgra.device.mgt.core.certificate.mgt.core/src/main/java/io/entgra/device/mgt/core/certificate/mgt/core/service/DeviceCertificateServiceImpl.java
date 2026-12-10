/*
 * Copyright (c) 2018 - 2026, Entgra (Pvt) Ltd. (http://www.entgra.io) All Rights Reserved.
 *
 * Entgra (Pvt) Ltd. licenses this file to you under the Apache License,
 * Version 2.0 (the "License"); you may not use this file except
 * in compliance with the License.
 * You may obtain a copy of the License at
 *
 *    http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied. See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package io.entgra.device.mgt.core.certificate.mgt.core.service;

import io.entgra.device.mgt.core.certificate.mgt.common.exception.DeviceCertificateException;
import io.entgra.device.mgt.core.certificate.mgt.common.service.DeviceCertificateService;
import io.entgra.device.mgt.core.certificate.mgt.core.cache.impl.CertificateCacheManagerImpl;
import io.entgra.device.mgt.core.certificate.mgt.core.dao.CertificateDAO;
import io.entgra.device.mgt.core.certificate.mgt.core.dao.CertificateManagementDAOException;
import io.entgra.device.mgt.core.certificate.mgt.core.dao.CertificateManagementDAOFactory;
import io.entgra.device.mgt.core.certificate.mgt.core.exception.TransactionManagementException;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.wso2.carbon.context.PrivilegedCarbonContext;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

public class DeviceCertificateServiceImpl implements DeviceCertificateService {

    private static final Log log = LogFactory.getLog(DeviceCertificateServiceImpl.class);

    @Override
    public void deleteCertificatesForDevices(List<String> deviceIdentifiers) throws DeviceCertificateException {
        int tenantId = PrivilegedCarbonContext.getThreadLocalCarbonContext().getTenantId();
        List<String> serials = new ArrayList<>();
        Connection connection = null;
        try {
            CertificateManagementDAOFactory.beginTransaction();
            connection = CertificateManagementDAOFactory.getConnection();
            CertificateDAO dao = CertificateManagementDAOFactory.getCertificateDAO();
            for (String identifier : deviceIdentifiers) {
                serials.addAll(dao.removeCertificatesForDevice(identifier, tenantId));
            }
            // The legacy factory commit helper swallows SQL errors; this path must propagate them.
            connection.commit();
        } catch (TransactionManagementException e) {
            String message = "Error starting device certificate cleanup";
            log.error(message, e);
            throw new DeviceCertificateException(message, e);
        } catch (CertificateManagementDAOException | SQLException e) {
            if (connection != null) {
                try {
                    connection.rollback();
                } catch (SQLException rollbackError) {
                    log.error("Error rolling back device certificate cleanup", rollbackError);
                    e.addSuppressed(rollbackError);
                }
            }
            String message = "Error cleaning up device certificates";
            log.error(message, e);
            throw new DeviceCertificateException(message, e);
        } finally {
            if (connection != null) {
                CertificateManagementDAOFactory.closeConnection();
            }
        }
        try {
            CertificateCacheManagerImpl.getInstance().removeCertificates(serials, tenantId);
        } catch (RuntimeException e) {
            String message = "Error invalidating removed device certificates";
            log.error(message, e);
            throw new DeviceCertificateException(message, e);
        }
    }
}
