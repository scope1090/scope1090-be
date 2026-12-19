package org.teamerum.api.airport;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AirportDirectoryTest {

    private static final String CSV =
            "id,ident,type,name,latitude_deg,longitude_deg,elevation_ft,scheduled_service\n"
                    + "1,RKSI,large_airport,Incheon,37.4602,126.4407,23,yes\n";

    @TempDir Path dir;

    @Test
    void 파일이_있으면_공항을_찾는다() throws IOException {
        Path file = dir.resolve("airports.csv");
        Files.writeString(file, CSV, StandardCharsets.UTF_8);

        AirportDirectory directory = new AirportDirectory(file.toString());

        assertThat(directory.available()).isTrue();
        assertThat(directory.find("RKSI")).isPresent();
        assertThat(directory.find("RKPC")).isEmpty();
    }

    @Test
    void 파일이_없으면_예외_없이_사용할_수_없다() {
        AirportDirectory directory = new AirportDirectory(dir.resolve("none.csv").toString());

        assertThat(directory.available()).isFalse();
        assertThat(directory.find("RKSI")).isEmpty();
    }

    @Test
    void 읽을_수_없는_파일이면_사용할_수_없다() throws IOException {
        Path file = dir.resolve("broken.csv");
        Files.writeString(file, "not,a,csv\n1,2\n", StandardCharsets.UTF_8);

        assertThat(new AirportDirectory(file.toString()).available()).isFalse();
    }
}
