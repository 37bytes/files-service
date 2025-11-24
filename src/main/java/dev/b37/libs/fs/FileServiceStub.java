package dev.b37.libs.fs;

import java.nio.file.Path;
import java.util.List;

public class FileServiceStub implements FileService {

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

    }

    @Override
    public byte[] get(Path path) throws FileServiceException {
        return null;
    }

    @Override
    public void delete(Path path) throws FileServiceException {

    }

    @Override
    public boolean exists(Path path) throws FileServiceException {
        return false;
    }

    @Override
    public List<FileObject> list(Path path) throws FileServiceException {
        return List.of();
    }
}
