package com.openmetrics.storage;

import java.io.IOException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.containers.Container;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;

/**
 * An S3-compatible store for tests: MinIO in a container, started once per test run, with the bucket
 * {@value #BUCKET}. Register it with {@link #register} in a {@code @DynamicPropertySource}. ClickHouse, in its own
 * container on the same Docker bridge network, reaches MinIO by its container address.
 */
public final class TestObjectStorage {

    /** The bucket the tests write to. */
    public static final String BUCKET = "openmetrics-test";

    private static final String USER = "openmetrics";

    private static final String PASSWORD = "openmetrics-test-secret";

    private static final GenericContainer<?> MINIO = new GenericContainer<>("minio/minio:RELEASE.2025-09-07T16-13-09Z")
            .withCommand("server", "/data")
            .withEnv("MINIO_ROOT_USER", USER)
            .withEnv("MINIO_ROOT_PASSWORD", PASSWORD)
            .withExposedPorts(9000)
            .waitingFor(Wait.forHttp("/minio/health/live").forPort(9000));

    static {
        MINIO.start();
        mc("alias", "set", "local", "http://localhost:9000", USER, PASSWORD);
        mc("mb", "--ignore-existing", "local/" + BUCKET);
    }

    private TestObjectStorage() {
    }

    /**
     * Points {@code openmetrics.storage} at the store.
     *
     * @param registry the test's property registry
     */
    public static void register(final DynamicPropertyRegistry registry) {
        registry.add("openmetrics.storage.endpoint", TestObjectStorage::endpoint);
        registry.add("openmetrics.storage.clickhouse-endpoint",
                () -> "http://" + address() + ":9000");
        registry.add("openmetrics.storage.bucket", () -> BUCKET);
        registry.add("openmetrics.storage.access-key-id", () -> USER);
        registry.add("openmetrics.storage.secret-access-key", () -> PASSWORD);
    }

    /**
     * Returns the S3 API's URL as the tests reach it.
     *
     * @return for example {@code http://localhost:49153}
     */
    public static String endpoint() {
        return "http://" + MINIO.getHost() + ":" + MINIO.getMappedPort(9000);
    }

    /**
     * Returns the URL of an object as ClickHouse reaches it, for reading it back with ClickHouse's {@code s3}
     * function.
     *
     * @param key the object's key
     * @return its URL
     */
    public static String clickHouseUrl(final String key) {
        return "http://" + address() + ":9000/" + BUCKET + "/" + key;
    }

    /** The access key, for ClickHouse's {@code s3} function in assertions. */
    public static String accessKeyId() {
        return USER;
    }

    /** Its secret. */
    public static String secretAccessKey() {
        return PASSWORD;
    }

    /** MinIO's address on the Docker network it shares with ClickHouse. */
    private static String address() {
        return MINIO.getContainerInfo().getNetworkSettings().getNetworks().values().iterator().next().getIpAddress();
    }

    private static void mc(final String... arguments) {
        final String[] command = new String[arguments.length + 1];
        command[0] = "mc";
        System.arraycopy(arguments, 0, command, 1, arguments.length);
        try {
            final Container.ExecResult result = MINIO.execInContainer(command);
            if (result.getExitCode() != 0) {
                throw new IllegalStateException("mc failed: " + result.getStderr());
            }
        } catch (final IOException exception) {
            throw new IllegalStateException(exception);
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }
}
