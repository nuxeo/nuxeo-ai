/*
 * (C) Copyright 2019 Nuxeo (http://nuxeo.com/) and others.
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
 *
 * Contributors:
 *     Gethin James
 */
package org.nuxeo.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.nuxeo.ai.enrichment.FatalEnrichmentError;
import org.nuxeo.ecm.core.api.NuxeoException;
import org.nuxeo.ecm.core.blob.BlobMetaImpl;
import org.nuxeo.ecm.core.blob.ManagedBlob;
import org.nuxeo.ecm.core.storage.sql.ImageHelperWithS3;
import org.nuxeo.ecm.platform.test.PlatformFeature;
import org.nuxeo.runtime.api.Framework;
import org.nuxeo.runtime.services.config.ConfigurationService;
import org.nuxeo.runtime.test.runner.Deploy;
import org.nuxeo.runtime.test.runner.Features;
import org.nuxeo.runtime.test.runner.FeaturesRunner;

import software.amazon.awssdk.awscore.exception.AwsErrorDetails;
import software.amazon.awssdk.awscore.exception.AwsServiceException;

@RunWith(FeaturesRunner.class)
@Features({ PlatformFeature.class })
@Deploy("org.nuxeo.ai.aws.aws-core")
@Deploy("org.nuxeo.runtime.aws")
@Deploy("org.nuxeo.ai.aws.aws-core:OSGI-INF/test-aws-config.xml")
public class TestAWSHelper {

    @Test
    public void testCustomCredentials() {
        assertEquals("MY_REGION", AWSHelper.getInstance().getRegion().id());
        assertEquals("MY_XML_ACCESS_KEY_ID",
                AWSHelper.getInstance().getCredentialsProvider().resolveCredentials().accessKeyId());
        assertEquals("MY_XML_SECRET_KEY",
                AWSHelper.getInstance().getCredentialsProvider().resolveCredentials().secretAccessKey());
    }

    @Test
    @Deploy("org.nuxeo.ai.aws.aws-core:OSGI-INF/test-aws-s3-enabled.xml")
    public void testS3HelperCreatedWhenS3Enabled() {
        // fresh instance, the AWSHelper singleton may have been created with another configuration
        assertNotNull(new AWSHelper().s3Helper);
    }

    @Test
    public void testNoS3HelperWhenS3Disabled() {
        assertNull(new AWSHelper().s3Helper);
    }

    @Test
    public void testAccessDeniedIsFatal() {
        AwsServiceException accessDenied = AwsServiceException.builder()
                                                              .awsErrorDetails(
                                                                      AwsErrorDetails.builder()
                                                                                     .errorCode("AccessDeniedException")
                                                                                     .serviceName("Rekognition")
                                                                                     .build())
                                                              .build();
        assertThrows(FatalEnrichmentError.class, () -> AWSHelper.handlingExceptions(() -> {
            throw accessDenied;
        }));
        assertThrows(FatalEnrichmentError.class, () -> AWSHelper.handlingExceptions(() -> {
            throw new NuxeoException(accessDenied);
        }));
    }

    @Test
    public void shouldFallBackToTheDefaultBucketWhenNoneIsConfigured() {
        // the bucket comes from ConfigurationService#getString, which replaced the removed #getProperty on LTS 2027
        assertEquals(AWSHelper.DEFAULT_S3_BUCKET, AWSHelper.getS3BucketName());
    }

    @Test
    public void theS3BucketKeyIsContributedSoItCanBeSetInNuxeoConf() {
        // ConfigurationService resolves contributed properties only, never nuxeo.conf on its own. The key
        // must therefore be declared in aws-service-config.xml as ${nuxeo.enrichment.aws.s3.bucket:=};
        // drop that line and the key becomes unreachable, with the fallback bucket used everywhere.
        ConfigurationService cs = Framework.getService(ConfigurationService.class);
        assertThat(cs.getProperties()).containsKey(AWSHelper.CONFIG_S3_BUCKET);
    }

    @Test
    @Deploy("org.nuxeo.ai.aws.aws-core:OSGI-INF/test-aws-s3-bucket.xml")
    public void shouldReadTheS3BucketFromTheConfiguration() {
        assertEquals("my-enrichment-bucket", AWSHelper.getS3BucketName());
    }

    @Test
    @Deploy("org.nuxeo.ai.aws.aws-core:OSGI-INF/test-aws-s3-bucket-blank.xml")
    public void shouldFallBackToTheDefaultBucketWhenConfiguredBlank() {
        // a key left empty in nuxeo.conf must not produce a blank bucket name in the Textract/Transcribe requests
        assertEquals(AWSHelper.DEFAULT_S3_BUCKET, AWSHelper.getS3BucketName());
    }

    @Test
    public void testNoVideoReferenceWithoutS3BlobProvider() {
        ImageHelperWithS3 s3Helper = new ImageHelperWithS3();
        assertNull(s3Helper.getVideo(null));
        ManagedBlob blob = new BlobMetaImpl("test", "video/mp4", "aKey", "aDigest", null, 1L);
        assertNull(s3Helper.getVideo(blob));
    }
}
