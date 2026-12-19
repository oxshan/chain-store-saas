package archfixture.order.controller;

import org.springframework.web.bind.annotation.RestController;

/** 违规：位于 controller 包但类名不以 Controller 结尾。 */
@RestController
public class BadNamedOrderEndpoint {
}
