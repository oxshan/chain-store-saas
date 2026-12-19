package archfixture.order.service;

import org.springframework.web.bind.annotation.RestController;

/** 违规：Controller 放错了包（位于 service 包而不是 controller 包）。 */
@RestController
public class BadMisplacedController {
}
