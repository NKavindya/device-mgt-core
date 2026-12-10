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
package io.entgra.device.mgt.core.certificate.mgt.common.service;

import io.entgra.device.mgt.core.certificate.mgt.common.exception.DeviceCertificateException;

import java.util.List;

/**
 * Removes the certificates associated with devices that are permanently deleted.
 */
public interface DeviceCertificateService {

    /**
     * Remove certificates associated with the supplied devices in the authenticated tenant.
     *
     * @param deviceIdentifiers exact persisted device identifiers
     * @throws DeviceCertificateException when cleanup cannot be completed
     */
    void deleteCertificatesForDevices(List<String> deviceIdentifiers) throws DeviceCertificateException;
}
