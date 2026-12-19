package com.mani.sheltertrust;

import com.mani.sheltertrust.demo.AdminProvisioningCommand;
import com.mani.sheltertrust.demo.DemoProvisioningCommand;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class ShelterTrustApplication {

    public static void main(String[] args) {
        if (args.length > 0 && "provision-admin".equals(args[0])) {
            System.exit(AdminProvisioningCommand.run(args, System.getenv(), System.out, System.err));
            return;
        }
        if (args.length > 0 && "provision-demo".equals(args[0])) {
            System.exit(DemoProvisioningCommand.run(args, System.getenv(), System.out, System.err));
            return;
        }
        SpringApplication.run(ShelterTrustApplication.class, args);
    }

}
