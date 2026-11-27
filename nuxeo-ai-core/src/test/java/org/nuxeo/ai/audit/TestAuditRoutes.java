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
package org.nuxeo.ai.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.nuxeo.ai.AIConstants.EXPORT_ACTION_NAME;

import java.util.Date;
import java.util.List;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.nuxeo.ai.AIConstants;
import org.nuxeo.audit.api.AuditQueryBuilder;
import org.nuxeo.audit.api.LogEntry;
import org.nuxeo.audit.service.AuditBackend;
import org.nuxeo.audit.service.AuditRouter;
import org.nuxeo.audit.service.AuditService;
import org.nuxeo.audit.test.AuditFeature;
import org.nuxeo.ecm.core.query.sql.model.Predicates;
import org.nuxeo.ecm.platform.test.PlatformFeature;
import org.nuxeo.runtime.api.Framework;
import org.nuxeo.runtime.test.runner.Deploy;
import org.nuxeo.runtime.test.runner.Features;
import org.nuxeo.runtime.test.runner.FeaturesRunner;

/**
 * Nuxeo AI builds its audit entries by hand instead of going through the automatic event ingestion path, so they only
 * reach a backend if a route matches them. An entry that matches no route is dropped without any warning, which is why
 * the routes are pinned here rather than left to the tests of each writer.
 */
@RunWith(FeaturesRunner.class)
@Features({ AuditFeature.class, PlatformFeature.class })
@Deploy("org.nuxeo.ai.ai-core:OSGI-INF/ai-audit-routes-contrib.xml")
public class TestAuditRoutes {

    protected static final String AI_CATEGORY = "AI";

    /** The event the similar content index computation audits, which also uses the AI category. */
    protected static final String INDEX_COMPUTATION_NAME = "ai/dedup_index";

    /** The event the dataset export computation audits. */
    protected static final String EXPORT_DONE_EVENT = "exportDone";

    @Test
    public void autoFilledEntriesReachTheBackend() {
        assertRouted(AI_CATEGORY, AIConstants.AUTO.FILLED.eventName());
    }

    @Test
    public void autoCorrectedEntriesReachTheBackend() {
        assertRouted(AI_CATEGORY, AIConstants.AUTO.CORRECTED.eventName());
    }

    @Test
    public void similarContentIndexEntriesReachTheBackend() {
        assertRouted(AI_CATEGORY, INDEX_COMPUTATION_NAME);
    }

    @Test
    public void datasetExportEntriesReachTheBackend() {
        // ExportDoneComputation audits under the bulk action name, not under the AI category
        assertRouted(EXPORT_ACTION_NAME, EXPORT_DONE_EVENT);
    }

    @Test
    public void entriesOfAnotherCategoryAreNotRouted() {
        // guards against a route that matches everything: it would send unrelated entries to the AI backend
        route(entry("NotAnAiCategory", "somethingHappened"));
        assertThat(queryLogs("NotAnAiCategory", "somethingHappened")).isEmpty();
    }

    protected void assertRouted(String category, String eventId) {
        assertThat(queryLogs(category, eventId)).as("%s/%s before routing", category, eventId).isEmpty();

        route(entry(category, eventId));

        assertThat(queryLogs(category, eventId)).as("%s/%s after routing", category, eventId).hasSize(1);
    }

    protected static LogEntry entry(String category, String eventId) {
        return LogEntry.builder(eventId, new Date()).category(category).comment("routing test").build();
    }

    protected static void route(LogEntry entry) {
        Framework.getService(AuditRouter.class).routeToBackends(List.of(entry));
    }

    protected static List<LogEntry> queryLogs(String category, String eventId) {
        AuditBackend backend = Framework.getService(AuditService.class).getAuditBackend("default");
        AuditQueryBuilder qb = new AuditQueryBuilder();
        qb.predicate(Predicates.eq("category", category)).and(Predicates.eq("eventId", eventId));
        return backend.queryLogs(qb);
    }
}
