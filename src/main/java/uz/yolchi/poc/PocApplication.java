package uz.yolchi.poc;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import uz.yolchi.poc.benchmark.BenchmarkRunner;

@SpringBootApplication
public class PocApplication {
    @Bean TransactionTemplate transactionTemplate(PlatformTransactionManager manager){return new TransactionTemplate(manager);}
    public static void main(String[] args) throws Exception {
        if(args.length==0){System.out.println("Synthetic-only PoC. Supply --broker=kafka|rabbit --rate=200 --duration=1800 [--mix=all-customers].");return;}
        try(var context=SpringApplication.run(PocApplication.class,args)){
            context.getBean(BenchmarkRunner.class).run(args);
        }
    }
}
