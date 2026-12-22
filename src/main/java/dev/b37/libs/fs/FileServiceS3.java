package dev.b37.libs.fs;

import com.amazonaws.auth.AWSCredentials;
import com.amazonaws.auth.AWSStaticCredentialsProvider;
import com.amazonaws.auth.BasicAWSCredentials;
import com.amazonaws.services.s3.AmazonS3;
import com.amazonaws.services.s3.AmazonS3ClientBuilder;
import com.amazonaws.services.s3.model.AmazonS3Exception;
import com.amazonaws.services.s3.model.DeleteObjectsRequest;
import com.amazonaws.services.s3.model.GetObjectRequest;
import com.amazonaws.services.s3.model.HeadBucketRequest;
import com.amazonaws.services.s3.model.ListObjectsV2Request;
import com.amazonaws.services.s3.model.ListObjectsV2Result;
import com.amazonaws.services.s3.model.ObjectMetadata;
import com.amazonaws.services.s3.model.PutObjectRequest;
import com.amazonaws.services.s3.model.S3Object;
import com.amazonaws.services.s3.model.S3ObjectSummary;
import com.amazonaws.services.s3.transfer.TransferManager;
import com.amazonaws.services.s3.transfer.TransferManagerBuilder;
import com.amazonaws.services.s3.transfer.Upload;
import com.amazonaws.util.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;

public class FileServiceS3 implements FileService {

    private final Logger log = LoggerFactory.getLogger(this.getClass());

    private static final long MB = 1024 * 1024;
    private static final String DELIMITER = "/";

    private final AmazonS3 s3client;
    private final TransferManager transferManager;
    private final String bucketName;
    private final String rootPrefixForList;

    public FileServiceS3(String accessKey, String secretKey, String bucketName, String url, String region) throws FileServiceException {
        this(accessKey, secretKey, bucketName, url, region, DELIMITER);
    }

    public FileServiceS3(String accessKey, String secretKey, String bucketName, String url, String region, String rootPrefixForList) throws FileServiceException {
        boolean bucketExists = false;
        try {
            AWSCredentials credentials = new BasicAWSCredentials(accessKey, secretKey);
            this.s3client = AmazonS3ClientBuilder
                    .standard()
                    .withPathStyleAccessEnabled(true)
                    .withCredentials(new AWSStaticCredentialsProvider(credentials))
                    .withEndpointConfiguration(
                            new AmazonS3ClientBuilder.EndpointConfiguration(url, region)
                    )
                    .build();
            this.transferManager = TransferManagerBuilder.standard()
                    .withS3Client(s3client)
                    .withMultipartUploadThreshold(50 * MB)
                    .withExecutorFactory(() -> Executors.newFixedThreadPool(20))
                    .build();
            bucketExists = doesBucketExist(bucketName);
            log.debug("S3 client initialization successfully");
        } catch (Exception e) {
            throw new FileServiceException("Error initialization S3 client", e);
        }
        if (!bucketExists) {
            throw new FileServiceException(String.format("Bucket %s not exists", bucketName));
        }
        if (!StringUtils.isNullOrEmpty(bucketName)) {
            this.bucketName = bucketName;
        } else {
            throw new FileServiceException("Not set bucketName");
        }
        this.rootPrefixForList = rootPrefixForList;
    }

    private boolean doesBucketExist(String bucketName) {
        try {
            s3client.headBucket(new HeadBucketRequest(bucketName));
            return true;
        } catch (AmazonS3Exception e) {
            if (e.getStatusCode() == 403) {
                // Бакет существует, но нет прав на его описание — считаем, что он есть.
                // Дальнейшие операции вернут осмысленную ошибку доступа при необходимости.
                return true;
            }
            if (e.getStatusCode() == 404) {
                return false;
            }
            throw e;
        }
    }

    @Override
    public void save(Path path, byte[] bytes) throws FileServiceException {
        save(path, bytes, false, null);
    }

    @Override
    public void save(Path path, byte[] bytes, boolean overwrite) throws FileServiceException {
        save(path, bytes, overwrite, null);
    }

    @Override
    public void save(Path path, byte[] bytes, boolean overwrite, String contentType) throws FileServiceException {
        log.debug("Start upload file {}, overwrite: {}", path, overwrite);
        if (!overwrite && exists(path)) {
            throw new FileServiceException(String.format("File/directory %s already exists, bucket %s", path, bucketName));
        }
        ObjectMetadata metadata = new ObjectMetadata();
        metadata.setContentLength(bytes.length);

        if (contentType != null) {
            metadata.setContentType(contentType);
        }

        try (InputStream content = new ByteArrayInputStream(bytes)) {
            PutObjectRequest putObjectRequest = new PutObjectRequest(bucketName, toObjectKey(path), content, metadata);
            Upload upload = transferManager.upload(putObjectRequest);
            upload.waitForUploadResult();
            log.debug("File {} uploaded", path);
        } catch (Exception e) {
           throw new FileServiceException(String.format("Error uploading file %s, bucket %s", path, bucketName), e);
        }
    }

    @Override
    public byte[] get(Path path) throws FileServiceException {
        log.debug("Get file {}", path);
        GetObjectRequest getObjectRequest = new GetObjectRequest(bucketName, toObjectKey(path));
        try (S3Object file = s3client.getObject(getObjectRequest)) {
            return file.getObjectContent().readAllBytes();
        } catch (Exception e) {
            throw new FileServiceException(String.format("Error downloading file %s, bucket %s", path, bucketName), e);
        }
    }

    /**
     * Удаляются только файлы (объекты), директорию (префикс) удалить нельзя, дл яэтого надо удалить все файлы внутри,
     * тогда префикс сам удалится
     */
    @Override
    public void delete(Path path) throws FileServiceException {
        try {
            log.debug("Delete file {}", path);
            DeleteObjectsRequest deleteObjectsRequest = new DeleteObjectsRequest(bucketName)
                    .withKeys(toObjectKey(path))
                    .withQuiet(true);
            s3client.deleteObjects(deleteObjectsRequest);
        } catch (Exception e) {
            throw new FileServiceException(String.format("Error deleting file %s, bucket %s", path, bucketName), e);
        }
    }

    /**
     * Чтобы файл (объект) не перезатер директорию (префикс) проверяется существования объекта, а после существование префикса (что он не пустой)
     */
    @Override
    public boolean exists(Path path) throws FileServiceException {
        try {
            log.debug("Check file/directory {} of exists", path);
            String key = path.toString();
            String normalizedKey = toObjectKey(path);
            return objectExists(key)
                    || (!normalizedKey.equals(key) && objectExists(normalizedKey))
                    || !list(path).isEmpty();
        } catch (Exception e) {
            throw new FileServiceException(String.format("Error checking file/directory %s, bucket %s", path, bucketName), e);
        }
    }

    @Override
    public List<FileObject> list(Path path) throws FileServiceException {
        String prefix = toObjectKey(path);
        if (!prefix.equalsIgnoreCase(rootPrefixForList)) {
            prefix += DELIMITER;
        }
        log.debug("List directory {}, source path {}", prefix, path);
        try {
            ListObjectsV2Request listObjectsRequest = new ListObjectsV2Request();
            listObjectsRequest.setBucketName(bucketName);
            listObjectsRequest.setDelimiter(DELIMITER);
            listObjectsRequest.setPrefix(prefix);

            ListObjectsV2Result list;
            List<FileObject> results = new ArrayList<>();

            do {
                list = s3client.listObjectsV2(listObjectsRequest);
                for (String commonPrefix : list.getCommonPrefixes()) {
                    String name = commonPrefix.replaceFirst("^" + prefix, "");
                    results.add(new FileObject(FileObjectType.DIRECTORY, name.substring(0, name.length() - 1)));
                }
                List<S3ObjectSummary> summaries = list.getObjectSummaries();
                for (S3ObjectSummary s : summaries) {
                    results.add(new FileObject(FileObjectType.FILE, s.getKey().replaceFirst("^" + prefix, "")));
                }
                // по-умолчанию возвращается 1000 объектов, поэтому выгружается по частям
                listObjectsRequest.setContinuationToken(list.getNextContinuationToken());
            } while (list.isTruncated());

            return results;
        } catch (Exception e) {
            throw new FileServiceException(String.format("Error listing %s, bucket %s", path, bucketName), e);
        }
    }

    private String toObjectKey(Path path) {
        return path.normalize().toString().replaceFirst("^" + DELIMITER, rootPrefixForList);
    }

    /**
     * Некоторые S3-совместимые хранилища отвечают 403 вместо 404 на HEAD несуществующего объекта
     * (в частности, для ключей с ведущим слешем). В отличие от doesObjectExist(), который считает
     * отсутствующим только 404, здесь 403 тоже трактуем как "объекта нет": существование директории
     * далее проверяется через list().
     */
    private boolean objectExists(String key) {
        try {
            s3client.getObjectMetadata(bucketName, key);
            return true;
        } catch (AmazonS3Exception e) {
            if (e.getStatusCode() == 403 || e.getStatusCode() == 404) {
                return false;
            }
            throw e;
        }
    }
}
