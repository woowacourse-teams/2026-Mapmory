package com.mapmory.backend.sharevideo;

import com.mapmory.backend.upload.api.PresignedRequest;
import com.mapmory.backend.upload.api.PresignedGetUrlProvider;
import org.springframework.stereotype.Service;

@Service
public class ShareVideoDownloadUrlService {

    private final PresignedGetUrlProvider presignedUrlProvider;

    public ShareVideoDownloadUrlService(final PresignedGetUrlProvider presignedUrlProvider) {
        this.presignedUrlProvider = presignedUrlProvider;
    }

    public ShareVideoDownloadUrl create(final String resultObjectKey) {
        PresignedRequest presigned = presignedUrlProvider.createPresignedGetUrl(resultObjectKey);
        return ShareVideoDownloadUrl.from(presigned.url(), presigned.expiration());
    }
}
