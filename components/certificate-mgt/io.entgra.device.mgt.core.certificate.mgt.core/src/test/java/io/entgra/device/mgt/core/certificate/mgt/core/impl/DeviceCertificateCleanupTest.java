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

package io.entgra.device.mgt.core.certificate.mgt.core.impl;

import io.entgra.device.mgt.core.certificate.mgt.core.cache.CertificateCacheManager;
import io.entgra.device.mgt.core.certificate.mgt.core.cache.impl.CertificateCacheManagerImpl;
import io.entgra.device.mgt.core.certificate.mgt.core.common.BaseDeviceManagementCertificateTest;
import io.entgra.device.mgt.core.certificate.mgt.core.dao.CertificateManagementDAOFactory;
import io.entgra.device.mgt.core.certificate.mgt.core.dto.CertificateResponse;
import io.entgra.device.mgt.core.certificate.mgt.core.service.CertificateManagementServiceImpl;
import io.entgra.device.mgt.core.device.mgt.common.exceptions.DeviceManagementException;
import io.entgra.device.mgt.core.device.mgt.core.config.DeviceConfigurationManager;
import org.h2.jdbcx.JdbcDataSource;
import org.mockito.Mockito;
import org.testng.Assert;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.wso2.carbon.context.PrivilegedCarbonContext;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.Collections;

/** Regression coverage for tenant/device association cleanup and cached aliases. */
public class DeviceCertificateCleanupTest extends BaseDeviceManagementCertificateTest {

    private JdbcDataSource fixtures;
    private CertificateCacheManager cache;
    private CertificateManagementServiceImpl service;

    @BeforeClass
    @Override
    public void init() throws Exception {
        initDataSource();
        DeviceConfigurationManager.getInstance().initConfig();
        DeviceConfigurationManager.getInstance().getDeviceManagementConfig()
                .getDeviceCacheConfiguration().setEnabled(true);
        DeviceConfigurationManager.getInstance().getDeviceManagementConfig()
                .getCertificateCacheConfiguration().setEnabled(true);
        cache = CertificateCacheManagerImpl.getInstance();
        service = CertificateManagementServiceImpl.getInstance();
    }

    @BeforeMethod
    public void prepareFixtures() throws Exception {
        PrivilegedCarbonContext.startTenantFlow();
        PrivilegedCarbonContext.getThreadLocalCarbonContext().setTenantId(71);
        PrivilegedCarbonContext.getThreadLocalCarbonContext().setTenantDomain("fixture.example");
        fixtures = new JdbcDataSource();
        fixtures.setURL("jdbc:h2:mem:certificate_cleanup_" + System.nanoTime() + ";DB_CLOSE_DELAY=-1");
        try (Connection connection = fixtures.getConnection()) {
            connection.createStatement().execute("CREATE TABLE DM_DEVICE_CERTIFICATE ("
                    + "ID INTEGER AUTO_INCREMENT PRIMARY KEY, SERIAL_NUMBER VARCHAR(500), TENANT_ID INTEGER, "
                    + "DEVICE_IDENTIFIER VARCHAR(300))");
        }
        CertificateManagementDAOFactory.init(fixtures);
    }

    @AfterMethod(alwaysRun = true)
    public void restoreContext() {
        CertificateManagementDAOFactory.init(getDataSource());
        PrivilegedCarbonContext.endTenantFlow();
    }

    @Test
    public void removesAllExactMatchesAndCachedAliases() throws Exception {
        for (int i = 0; i < 16; i++) {
            insert("fixture-target-" + i, 71, "fixture-device-01");
        }
        insert("fixture-second", 71, "fixture-device-02");
        insert("fixture-target-0", 72, "fixture-device-01");
        insert("fixture-prefix", 71, "fixture-device-010");
        insert("fixture-suffix", 71, "xfixture-device-01");
        insert("fixture-upload", 71, null);
        insert("fixture-blank", 71, "");
        warm("fixture-target-0", "fixture-cn-target", 71);
        warm("fixture-prefix", "fixture-cn-prefix", 71);
        CertificateResponse foreign = response("fixture-target-0", 72);
        cache.addCertificateByCN("fixture-cn-foreign", foreign);

        service.deleteCertificatesForDevices(Arrays.asList("fixture-device-01", "fixture-device-02"));

        Assert.assertEquals(count(71, "fixture-device-01"), 0);
        Assert.assertEquals(count(71, "fixture-device-02"), 0);
        Assert.assertEquals(count(72, "fixture-device-01"), 1);
        Assert.assertEquals(count(71, "fixture-device-010"), 1);
        Assert.assertEquals(count(71, "xfixture-device-01"), 1);
        Assert.assertEquals(total(), 5);
        Assert.assertNull(cache.getCertificateBySerial("fixture-target-0"));
        Assert.assertNull(cache.getCertificateByCN("fixture-cn-target"));
        Assert.assertNotNull(cache.getCertificateByCN("fixture-cn-prefix"));
        Assert.assertNotNull(cache.getCertificateByCN("fixture-cn-foreign"));
    }

    @Test
    public void wildcardCharactersAreLiteralAndAbsenceIsSuccessful() throws Exception {
        insert("fixture-literal", 71, "fixture_%");
        insert("fixture-neighbor", 71, "fixture-ab");
        insert("fixture-unassociated", 71, " ");
        service.deleteCertificatesForDevices(Arrays.asList("fixture_%", "fixture-missing", null, "", " "));
        Assert.assertEquals(count(71, "fixture_%"), 0);
        Assert.assertEquals(count(71, "fixture-ab"), 1);
        Assert.assertEquals(total(), 2);
        service.deleteCertificatesForDevices(Collections.singletonList("fixture_%"));
        service.deleteCertificatesForDevices(Collections.emptyList());
        service.deleteCertificatesForDevices(null);
        Assert.assertEquals(total(), 2);
    }

    @Test
    public void storageFailurePropagatesAndReleasesConnection() throws Exception {
        try (Connection connection = fixtures.getConnection()) {
            connection.createStatement().execute("DROP TABLE DM_DEVICE_CERTIFICATE");
        }
        Assert.expectThrows(DeviceManagementException.class,
                () -> service.deleteCertificatesForDevices(Collections.singletonList("fixture-device-01")));
        CertificateManagementDAOFactory.openConnection();
        CertificateManagementDAOFactory.closeConnection();
    }

    @Test
    public void commitFailureRollsBackAndDoesNotEvictCache() throws Exception {
        insert("fixture-commit", 71, "fixture-device-01");
        warm("fixture-commit", "fixture-cn-commit", 71);
        DataSource failing = Mockito.mock(DataSource.class);
        Connection transaction = Mockito.spy(fixtures.getConnection());
        Mockito.doThrow(new SQLException("synthetic commit failure")).when(transaction).commit();
        Mockito.when(failing.getConnection()).thenReturn(fixtures.getConnection(), transaction);
        CertificateManagementDAOFactory.init(failing);
        Assert.expectThrows(DeviceManagementException.class,
                () -> service.deleteCertificatesForDevices(Collections.singletonList("fixture-device-01")));
        Mockito.verify(transaction).rollback();
        Mockito.verify(transaction).close();
        Assert.assertEquals(count(71, "fixture-device-01"), 1);
        Assert.assertNotNull(cache.getCertificateBySerial("fixture-commit"));
        Assert.assertNotNull(cache.getCertificateByCN("fixture-cn-commit"));
    }

    @Test
    public void cacheFailureAfterCommitPropagates() throws Exception {
        insert("fixture-cache-failure", 71, "fixture-device-01");
        java.lang.reflect.Field singleton = CertificateCacheManagerImpl.class
                .getDeclaredField("certificateCacheManager");
        singleton.setAccessible(true);
        Object original = singleton.get(null);
        CertificateCacheManager failing = Mockito.mock(CertificateCacheManager.class);
        Mockito.doThrow(new IllegalStateException("synthetic eviction failure"))
                .when(failing).removeCertificates(Mockito.anyCollection(), Mockito.eq(71));
        singleton.set(null, failing);
        try {
            Assert.expectThrows(DeviceManagementException.class,
                    () -> service.deleteCertificatesForDevices(Collections.singletonList("fixture-device-01")));
            Assert.assertEquals(total(), 0, "Certificate commit completed before eviction failure");
        } finally {
            singleton.set(null, original);
        }
    }

    @Test
    public void disabledCacheStillAllowsCleanup() throws Exception {
        insert("fixture-disabled-cache", 71, "fixture-device-01");
        DeviceConfigurationManager.getInstance().getDeviceManagementConfig()
                .getDeviceCacheConfiguration().setEnabled(false);
        try {
            service.deleteCertificatesForDevices(Collections.singletonList("fixture-device-01"));
            Assert.assertEquals(total(), 0);
        } finally {
            DeviceConfigurationManager.getInstance().getDeviceManagementConfig()
                    .getDeviceCacheConfiguration().setEnabled(true);
        }
    }

    /** Insert an obviously synthetic association without crypto material. */
    private void insert(String serial, int tenant, String identifier) throws SQLException {
        try (Connection connection = fixtures.getConnection(); PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO DM_DEVICE_CERTIFICATE (SERIAL_NUMBER,TENANT_ID,DEVICE_IDENTIFIER) VALUES (?,?,?)")) {
            statement.setString(1, serial);
            statement.setInt(2, tenant);
            statement.setString(3, identifier);
            statement.executeUpdate();
        }
    }

    /** Count exact associations independently of the production selector. */
    private int count(int tenant, String identifier) throws SQLException {
        try (Connection connection = fixtures.getConnection(); PreparedStatement statement = connection.prepareStatement(
                "SELECT COUNT(*) FROM DM_DEVICE_CERTIFICATE WHERE TENANT_ID=? AND DEVICE_IDENTIFIER=?")) {
            statement.setInt(1, tenant);
            statement.setString(2, identifier);
            try (ResultSet result = statement.executeQuery()) {
                result.next();
                return result.getInt(1);
            }
        }
    }

    /** Count all fixture rows, including blank associations. */
    private int total() throws SQLException {
        try (Connection connection = fixtures.getConnection();
             ResultSet result = connection.createStatement().executeQuery("SELECT COUNT(*) FROM DM_DEVICE_CERTIFICATE")) {
            result.next();
            return result.getInt(1);
        }
    }

    /** Populate both supported cache aliases for a synthetic serial. */
    private void warm(String serial, String commonName, int tenant) {
        CertificateResponse response = response(serial, tenant);
        cache.addCertificateBySerial(serial, response);
        cache.addCertificateByCN(commonName, response);
    }

    /** Create cache metadata without private keys or real certificates. */
    private CertificateResponse response(String serial, int tenant) {
        CertificateResponse response = new CertificateResponse();
        response.setSerialNumber(serial);
        response.setTenantId(tenant);
        return response;
    }
}
