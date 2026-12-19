package org.teamerum.processor.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.teamerum.common.geo.AirportIndex;

class AirportIndexLoaderTest {

    private static final String HEADER =
            "id,ident,type,name,latitude_deg,longitude_deg,elevation_ft,scheduled_service\n";

    @TempDir Path dir;

    private Path write(String name, String content) throws IOException {
        Path file = dir.resolve(name);
        Files.writeString(file, content, StandardCharsets.UTF_8);
        return file;
    }

    @Test
    void 파일이_있으면_공항을_읽는다() throws IOException {
        Path file =
                write(
                        "airports.csv",
                        HEADER
                                + "1,RKSI,large_airport,Incheon,37.4602,126.4407,23,yes\n"
                                + "2,RKXX,heliport,Pad,37.5,127.0,10,no\n");

        AirportIndex index = AirportIndexLoader.load(file.toString());

        assertThat(index.size()).isEqualTo(1);
        assertThat(index.byIcao("RKSI")).isPresent();
        assertThat(index.nearest(37.46, 126.44, 10.0)).isPresent();
    }

    @Test
    void 파일이_없으면_예외_없이_빈_인덱스다() {
        AirportIndex index = AirportIndexLoader.load(dir.resolve("none.csv").toString());

        assertThat(index.size()).isZero();
        assertThat(index.nearest(37.46, 126.44, 10.0)).isEmpty();
    }

    @Test
    void 빈_파일이면_빈_인덱스다() throws IOException {
        Path file = write("empty.csv", "");

        assertThat(AirportIndexLoader.load(file.toString()).size()).isZero();
    }

    @Test
    void 필수_컬럼이_없으면_빈_인덱스다() throws IOException {
        Path file = write("bad.csv", "a,b,c\n1,2,3\n");

        assertThat(AirportIndexLoader.load(file.toString()).size()).isZero();
    }

    @Test
    void 경로가_폴더이면_빈_인덱스다() {
        assertThat(AirportIndexLoader.load(dir.toString()).size()).isZero();
    }
}
