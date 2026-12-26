package pt.contias;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@EnableScheduling
@SpringBootApplication
public class Contias {
    public static void main(String[] args) {
        SpringApplication.run(Contias.class, args);
    }
}
