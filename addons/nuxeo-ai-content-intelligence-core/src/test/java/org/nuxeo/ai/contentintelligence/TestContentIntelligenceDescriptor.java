/*
 * (C) Copyright 2026 Hyland (http://hyland.com/) and others.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.nuxeo.ai.contentintelligence;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class TestContentIntelligenceDescriptor {

    protected static ContentIntelligenceDescriptor complete() {
        ContentIntelligenceDescriptor desc = new ContentIntelligenceDescriptor();
        desc.name = "default";
        desc.authenticationBaseUrl = "https://auth.example.com";
        desc.baseUrl = "https://ke.example.com";
        desc.tokenGrantType = "client_credentials";
        desc.tokenScope = "environment_authorization";
        desc.clientId = "client";
        desc.clientSecret = "secret";
        desc.pullResultsMaxTries = "60";
        desc.pullResultsSleepInterval = "3000";
        return desc;
    }

    @Test
    public void shouldOverrideOnlyTheGivenFields() {
        ContentIntelligenceDescriptor override = new ContentIntelligenceDescriptor();
        override.name = "default";
        override.clientSecret = "rotated";
        // blank values, e.g. from an unset ${...:=} property, do not erase the merged ones
        override.clientId = "";
        override.pullResultsSleepInterval = "500";

        ContentIntelligenceDescriptor merged = (ContentIntelligenceDescriptor) complete().merge(override);

        assertEquals("default", merged.getName());
        assertEquals("https://auth.example.com", merged.getAuthenticationBaseUrl());
        assertEquals("https://ke.example.com", merged.getBaseUrl());
        assertEquals("client_credentials", merged.getTokenGrantType());
        assertEquals("environment_authorization", merged.getTokenScope());
        assertEquals("client", merged.getClientId());
        assertEquals("rotated", merged.getClientSecret());
        assertEquals("60", merged.getPullResultsMaxTries());
        assertEquals("500", merged.getPullResultsSleepInterval());
        assertTrue(merged.hasAllValues());
    }

    @Test
    public void shouldCompleteAnIncompleteConfiguration() {
        ContentIntelligenceDescriptor incomplete = complete();
        incomplete.clientSecret = "";
        ContentIntelligenceDescriptor secret = new ContentIntelligenceDescriptor();
        secret.name = "default";
        secret.clientSecret = "secret";

        assertTrue(((ContentIntelligenceDescriptor) incomplete.merge(secret)).hasAllValues());
    }
}
