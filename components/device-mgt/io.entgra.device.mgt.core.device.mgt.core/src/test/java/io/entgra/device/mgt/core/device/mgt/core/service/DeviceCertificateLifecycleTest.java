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
package io.entgra.device.mgt.core.device.mgt.core.service;

import io.entgra.device.mgt.core.device.mgt.common.Device;
import io.entgra.device.mgt.core.certificate.mgt.common.exception.DeviceCertificateException;
import io.entgra.device.mgt.core.certificate.mgt.common.service.DeviceCertificateService;
import io.entgra.device.mgt.core.device.mgt.common.DeviceManager;
import io.entgra.device.mgt.core.device.mgt.common.EnrolmentInfo;
import io.entgra.device.mgt.core.device.mgt.common.exceptions.DeviceManagementException;
import io.entgra.device.mgt.core.device.mgt.common.exceptions.InvalidDeviceException;
import io.entgra.device.mgt.core.device.mgt.common.spi.DeviceManagementService;
import io.entgra.device.mgt.core.device.mgt.core.DeviceManagementPluginRepository;
import io.entgra.device.mgt.core.device.mgt.core.dao.DeviceDAO;
import io.entgra.device.mgt.core.device.mgt.core.dao.DeviceManagementDAOFactory;
import io.entgra.device.mgt.core.device.mgt.core.internal.DeviceManagementDataHolder;
import io.entgra.device.mgt.core.device.mgt.core.util.HttpReportingUtil;
import io.entgra.device.mgt.core.realtime.notification.mgt.common.service.RealtimeNotificationManagementService;
import org.mockito.InOrder;
import org.mockito.Mockito;
import org.powermock.api.mockito.PowerMockito;
import org.powermock.core.classloader.annotations.PowerMockIgnore;
import org.powermock.core.classloader.annotations.PrepareForTest;
import org.powermock.modules.testng.PowerMockTestCase;
import org.powermock.reflect.Whitebox;
import org.testng.Assert;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.wso2.carbon.context.CarbonContext;
import java.util.Collections;

@PowerMockIgnore({"javax.management.*", "javax.net.ssl.*", "org.apache.log4j.*", "org.mockito.*"})
@org.powermock.core.classloader.annotations.SuppressStaticInitializationFor("org.wso2.carbon.context.CarbonContext")
@PrepareForTest({DeviceManagementDAOFactory.class, CarbonContext.class,
        HttpReportingUtil.class})
public class DeviceCertificateLifecycleTest extends PowerMockTestCase {
    private DeviceManagementProviderServiceImpl provider;
    private DeviceDAO dao;
    private DeviceManager plugin;
    private DeviceCertificateService cleanup;
    private Device device;
    private DeviceCertificateService previousCleanup;
    private RealtimeNotificationManagementService previousNotifications;

    @BeforeMethod
    public void setup() throws Exception {
        PowerMockito.mockStatic(DeviceManagementDAOFactory.class);
        PowerMockito.mockStatic(CarbonContext.class);
        PowerMockito.mockStatic(HttpReportingUtil.class);
        CarbonContext context = Mockito.mock(CarbonContext.class);
        Mockito.when(CarbonContext.getThreadLocalCarbonContext()).thenReturn(context);
        Mockito.when(context.getTenantId()).thenReturn(7);
        provider = Mockito.mock(DeviceManagementProviderServiceImpl.class, Mockito.CALLS_REAL_METHODS);
        dao = Mockito.mock(DeviceDAO.class);
        Whitebox.setInternalState(provider, "deviceDAO", dao);
        DeviceManagementPluginRepository repository = Mockito.mock(DeviceManagementPluginRepository.class);
        Whitebox.setInternalState(provider, "pluginRepository", repository);
        DeviceManagementService typeService = Mockito.mock(DeviceManagementService.class);
        plugin = Mockito.mock(DeviceManager.class);
        Mockito.when(repository.getDeviceManagementService("android", 7)).thenReturn(typeService);
        Mockito.when(typeService.getDeviceManager()).thenReturn(plugin);
        device = new Device();
        device.setId(42);
        device.setDeviceIdentifier("dev-1");
        device.setType("android");
        EnrolmentInfo enrollment = new EnrolmentInfo();
        enrollment.setId(43);
        enrollment.setStatus(EnrolmentInfo.Status.REMOVED);
        device.setEnrolmentInfo(enrollment);
        Mockito.when(dao.getDevicesByIdentifiers(Collections.singletonList("dev-1"), 7))
                .thenReturn(Collections.singletonList(device));
        Mockito.doNothing().when(provider).removeDevicesFromCache(Mockito.anyList());
        DeviceManagementDataHolder holder = DeviceManagementDataHolder.getInstance();
        previousCleanup = holder.getDeviceCertificateService();
        previousNotifications = holder.getRealtimeNotificationManagementService();
        cleanup = Mockito.mock(DeviceCertificateService.class);
        holder.setDeviceCertificateService(cleanup);
        holder.setRealtimeNotificationManagementService(Mockito.mock(RealtimeNotificationManagementService.class));
    }

    @AfterMethod(alwaysRun = true)
    public void restore() {
        DeviceManagementDataHolder.getInstance().setDeviceCertificateService(previousCleanup);
        DeviceManagementDataHolder.getInstance().setRealtimeNotificationManagementService(previousNotifications);
    }

    @Test(description = "UT-01 DCC-AC-001 permanent-delete cleanup precedes device removal")
    public void successfulCleanupPrecedesDeviceDelete() throws Exception {
        Assert.assertTrue(provider.deleteDevices(Collections.singletonList("dev-1")));
        InOrder order = Mockito.inOrder(cleanup, dao, plugin);
        order.verify(cleanup).deleteCertificatesForDevices(Collections.singletonList("dev-1"));
        order.verify(dao).deleteDevices(Mockito.anyList(), Mockito.anyList(), Mockito.anyList(),
                Mockito.anyList(), Mockito.eq(7));
        order.verify(plugin).deleteDevices(Collections.singletonList("dev-1"));
    }

    @Test(description = "UT-02 DCC-AC-002 non-REMOVED devices never trigger cleanup")
    public void activeDeviceDoesNotTriggerCleanup() throws Exception {
        device.getEnrolmentInfo().setStatus(EnrolmentInfo.Status.ACTIVE);
        try {
            provider.deleteDevices(Collections.singletonList("dev-1"));
            Assert.fail("Non-REMOVED device must be rejected");
        } catch (InvalidDeviceException expected) {
            Mockito.verifyZeroInteractions(cleanup);
        }
    }

    @Test(description = "UT-06 DCC-AC-006 cleanup failure aborts before core/plugin deletion")
    public void cleanupFailureCannotReportSuccess() throws Exception {
        DeviceCertificateException cause = new DeviceCertificateException("synthetic cleanup failure");
        Mockito.doThrow(cause).when(cleanup).deleteCertificatesForDevices(Collections.singletonList("dev-1"));
        try {
            provider.deleteDevices(Collections.singletonList("dev-1"));
            Assert.fail("Cleanup failure must propagate");
        } catch (DeviceManagementException e) {
            Assert.assertSame(e.getCause(), cause);
        }
        Mockito.verify(dao, Mockito.never()).deleteDevices(Mockito.anyList(), Mockito.anyList(),
                Mockito.anyList(), Mockito.anyList(), Mockito.anyInt());
        Mockito.verify(plugin, Mockito.never()).deleteDevices(Mockito.anyList());
    }

    @Test(description = "UT-06 DCC-AC-006 absent cleanup service fails closed")
    public void unavailableCleanupServiceCannotReportSuccess() throws Exception {
        DeviceManagementDataHolder.getInstance().setDeviceCertificateService(null);
        try {
            provider.deleteDevices(Collections.singletonList("dev-1"));
            Assert.fail("Missing service must not bypass cleanup");
        } catch (DeviceManagementException expected) {
            Mockito.verify(dao, Mockito.never()).deleteDevices(Mockito.anyList(), Mockito.anyList(),
                    Mockito.anyList(), Mockito.anyList(), Mockito.anyInt());
        }
    }
}
