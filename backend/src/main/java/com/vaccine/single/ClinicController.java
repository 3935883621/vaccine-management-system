package com.vaccine.single;

import com.vaccine.common.Result;
import com.vaccine.security.Role;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class ClinicController {
    private final ClinicService service;
    private final SingleSettings settings;
    private final SingleSchema schema;
    private final RoomService rooms;
    private final ResidentVaccineService catalogue;
    @GetMapping("/rooms") public Result<?> rooms(){return Result.ok(rooms.list());}
    @PostMapping("/rooms") public Result<?> room(@RequestBody Map<String,Object> m){return Result.ok(rooms.create(m));}
    @PutMapping("/rooms/{id}") public Result<?> room(@PathVariable long id,@RequestBody Map<String,Object> m){rooms.update(id,m);return Result.ok();}
    @PutMapping("/rooms/{id}/enabled") public Result<?> roomEnabled(@PathVariable long id,@RequestBody Map<String,Object> m){rooms.enabled(id,m);return Result.ok();}
    @GetMapping("/rooms/availability") public Result<?> roomAvailability(@RequestParam Map<String,Object> m){return Result.ok(rooms.availability(m));}
    @GetMapping("/resident/vaccines") public Result<?> residentVaccines(@RequestParam Map<String,Object> m){return Result.ok(catalogue.list(m));}
    @GetMapping("/resident/vaccines/{id}") public Result<?> residentVaccine(@PathVariable long id,@RequestParam Map<String,Object> m){return Result.ok(catalogue.detail(id,m));}
    @GetMapping("/ping") public Result<?> ping() {
        if(!schema.ready()) throw new com.vaccine.common.BusinessException(503,"数据初始化中");
        return Result.ok(Map.of("version","1.3","mode","single-institution"));
    }
    @PostMapping("/auth/login") public Result<?> login(@RequestBody Map<String,Object> m) {return Result.ok(service.login(m));}
    @PostMapping("/auth/register") public Result<?> register(@RequestBody Map<String,Object> m) {return Result.ok(service.register(m));}
    @GetMapping("/auth/me") public Result<?> me() {return Result.ok(service.me());}
    @PostMapping("/auth/password") public Result<?> password(@RequestBody Map<String,Object> m) {service.changePassword(m);return Result.ok();}
    @GetMapping("/institution") public Result<?> institution() {return Result.ok(settings.institution());}
    @PutMapping("/institution") public Result<?> institution(@RequestBody Map<String,Object> m) throws Exception {service.role(Role.SUPER_ADMIN);settings.institution(m);return Result.ok();}
    @GetMapping("/accounts") public Result<?> accounts() {return Result.ok(service.accounts());}
    @PostMapping("/accounts") public Result<?> account(@RequestBody Map<String,Object> m) {return Result.ok(service.account(m));}
    @PutMapping("/accounts/{id}/enabled") public Result<?> accountEnabled(@PathVariable long id,@RequestBody Map<String,Object> m) {service.accountEnabled(id,m);return Result.ok();}
    @GetMapping("/profile") public Result<?> profile() {return Result.ok(service.profile());}
    @PutMapping("/profile") public Result<?> profile(@RequestBody Map<String,Object> m) {service.profile(m);return Result.ok();}
    @GetMapping("/vaccines") public Result<?> vaccines() {return Result.ok(service.vaccines());}
    @PostMapping("/vaccines") public Result<?> vaccine(@RequestBody Map<String,Object> m) {return Result.ok(service.vaccine(m));}
    @PutMapping("/vaccines/{id}/enabled") public Result<?> vaccineEnabled(@PathVariable long id,@RequestBody Map<String,Object> m) {service.resourceEnabled("vaccine",id,m);return Result.ok();}
    @GetMapping("/staff") public Result<?> staff() {return Result.ok(service.staff());}
    @PostMapping("/staff") public Result<?> staff(@RequestBody Map<String,Object> m) {return Result.ok(service.staff(m));}
    @PutMapping("/staff/{id}") public Result<?> staffUpdate(@PathVariable long id,@RequestBody Map<String,Object> m) {service.staffUpdate(id,m);return Result.ok();}
    @PostMapping("/staff/{id}/account") public Result<?> nurseAccount(@PathVariable long id,@RequestBody Map<String,Object> m) {return Result.ok(service.nurseAccount(id,m));}
    @GetMapping("/nurse-profile") public Result<?> nurseProfile() {return Result.ok(service.nurseProfile());}
    @PutMapping("/staff/{id}/enabled") public Result<?> staffEnabled(@PathVariable long id,@RequestBody Map<String,Object> m) {service.resourceEnabled("staff",id,m);return Result.ok();}
    @GetMapping("/batches") public Result<?> batches() {return Result.ok(service.batches());}
    @PutMapping("/batches/{id}/price") public Result<?> price(@PathVariable long id,@RequestBody Map<String,Object> m) {service.price(id,m);return Result.ok();}
    @GetMapping("/receipts") public Result<?> receipts() {return Result.ok(service.receipts());}
    @PostMapping("/receipts") public Result<?> receipt(@RequestBody Map<String,Object> m) {return Result.ok(service.receipt(m));}
    @PostMapping("/receipts/{id}/payment") public Result<?> payment(@PathVariable long id,@RequestBody Map<String,Object> m) {return Result.ok(service.payReceipt(id,m));}
    @GetMapping("/shifts") public Result<?> shifts(@RequestParam Map<String,Object> m) {return Result.ok(service.shifts(m));}
    @PostMapping("/shifts") public Result<?> draft(@RequestBody Map<String,Object> m) {return Result.ok(service.draft(m));}
    @DeleteMapping("/shifts/{id}") public Result<?> deleteDraft(@PathVariable long id) {service.deleteDraft(id);return Result.ok();}
    @PutMapping("/shifts/{id}") public Result<?> updateDraft(@PathVariable long id,@RequestBody Map<String,Object> m) {service.updateDraft(id,m);return Result.ok();}
    @PostMapping("/shifts/{id}/publish") public Result<?> publish(@PathVariable long id) {return Result.ok(service.publish(id));}
    @PostMapping("/shifts/{id}/cancel") public Result<?> cancelShift(@PathVariable long id,@RequestBody Map<String,Object> m) {service.close(id,m,true);return Result.ok();}
    @PostMapping("/shifts/{id}/end") public Result<?> end(@PathVariable long id,@RequestBody Map<String,Object> m) {service.close(id,m,false);return Result.ok();}
    @GetMapping("/appointments") public Result<?> appointments(@RequestParam Map<String,Object> m) {return Result.ok(service.appointments(m));}
    @PostMapping("/appointments") public Result<?> book(@RequestBody Map<String,Object> m) {return Result.ok(service.book(m));}
    @PostMapping("/appointments/{id}/prepay") public Result<?> prepay(@PathVariable long id,@RequestBody Map<String,Object> m) {return Result.ok(service.prepay(id,m));}
    @PostMapping("/appointments/{id}/simulate-balance") public Result<?> balance(@PathVariable long id,@RequestBody Map<String,Object> m) {return Result.ok(service.simulateBalance(id,m));}
    @GetMapping("/appointments/{id}/cancellation-quote") public Result<?> quote(@PathVariable long id) {return Result.ok(service.cancellationQuote(id));}
    @PostMapping("/appointments/{id}/cancel") public Result<?> cancel(@PathVariable long id,@RequestBody Map<String,Object> m) {service.cancel(id,m);return Result.ok();}
    @PostMapping("/appointments/{id}/precheck") public Result<?> precheck(@PathVariable long id,@RequestBody Map<String,Object> m) {service.precheck(id,m);return Result.ok();}
    @PostMapping("/appointments/{id}/charge") public Result<?> charge(@PathVariable long id) {return Result.ok(service.charge(id));}
    @PostMapping("/appointments/{id}/not-vaccinated") public Result<?> notVaccinated(@PathVariable long id,@RequestBody Map<String,Object> m) {service.notVaccinated(id,m);return Result.ok();}
    @PostMapping("/appointments/{id}/complete") public Result<?> complete(@PathVariable long id,@RequestBody Map<String,Object> m) {return Result.ok(service.complete(id,m));}
    @PostMapping("/records/{id}/observation") public Result<?> observation(@PathVariable long id,@RequestBody Map<String,Object> m) {service.observation(id,m);return Result.ok();}
    @PostMapping("/charges/{id}/collection") public Result<?> collection(@PathVariable long id,@RequestBody Map<String,Object> m) {return Result.ok(service.collect(id,m));}
    @PostMapping("/charges/{id}/refund") public Result<?> refund(@PathVariable long id,@RequestBody Map<String,Object> m) {return Result.ok(service.refund(id,m));}
    @GetMapping("/inventory-transactions") public Result<?> inventory() {return Result.ok(service.ledger());}
    @GetMapping("/finance") public Result<?> finance(@RequestParam Map<String,Object> m) {return Result.ok(service.finance(m));}
}
