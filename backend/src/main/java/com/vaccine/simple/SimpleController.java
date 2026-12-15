package com.vaccine.simple;

import com.vaccine.common.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class SimpleController {
    private final AccountService accounts;
    private final InventoryService inventory;
    private final ScheduleService schedule;
    private final SimpleSettings settings;
    private final RoomService rooms;
    private final ShiftTimetable timetable;
    @GetMapping("/timetable-slots") public Result<?> timetable() { return Result.ok(timetable.metadata()); }
    @GetMapping("/rooms") public Result<?> rooms() { return Result.ok(rooms.list()); }
    @PostMapping("/rooms") public Result<?> room(@RequestBody Map<String,Object> m) { return Result.ok(rooms.save(null,m)); }
    @PutMapping("/rooms/{id}") public Result<?> room(@PathVariable long id,@RequestBody Map<String,Object> m) { return Result.ok(rooms.save(id,m)); }
    @PutMapping("/rooms/{id}/enabled") public Result<?> roomEnabled(@PathVariable long id,@RequestBody Map<String,Object> m) { rooms.enable(id,m);return Result.ok(); }
    @GetMapping("/ping") public Result<?> ping() { return Result.ok(Map.of("version","simple-v1","business_entities",9,"tables",8,"foreign_keys",13,"roles",5)); }
    @PostMapping("/auth/login") public Result<?> login(@RequestBody Map<String,Object> m) { return Result.ok(accounts.login(m)); }
    @PostMapping("/auth/register") public Result<?> register(@RequestBody Map<String,Object> m) { return Result.ok(accounts.register(m)); }
    @GetMapping("/auth/me") public Result<?> me() { return Result.ok(accounts.me()); }
    @PutMapping("/auth/password") public Result<?> password(@RequestBody Map<String,Object> m) { accounts.password(m);return Result.ok(); }
    @PutMapping("/resident/profile") public Result<?> profile(@RequestBody Map<String,Object> m) { accounts.profile(m);return Result.ok(); }
    @GetMapping("/accounts") public Result<?> accounts() { return Result.ok(accounts.accounts()); }
    @PostMapping("/accounts") public Result<?> account(@RequestBody Map<String,Object> m) { return Result.ok(accounts.create(m)); }
    @PutMapping("/accounts/{id}/enabled") public Result<?> enabled(@PathVariable long id,@RequestBody Map<String,Object> m) { accounts.enable(id,m);return Result.ok(); }
    @GetMapping("/nurses") public Result<?> nurses() { return Result.ok(accounts.nurses()); }
    @GetMapping("/nurse-profile") public Result<?> nurseProfile() { return Result.ok(accounts.nurseProfile()); }
    @PutMapping("/nurses/{id}") public Result<?> nurse(@PathVariable long id,@RequestBody Map<String,Object> m) { accounts.nurse(id,m);return Result.ok(); }
    @GetMapping("/vaccines") public Result<?> vaccines() { return Result.ok(inventory.vaccines()); }
    @PostMapping("/vaccines") public Result<?> vaccine(@RequestBody Map<String,Object> m) { return Result.ok(inventory.save(null,m)); }
    @PutMapping("/vaccines/{id}") public Result<?> vaccineUpdate(@PathVariable long id,@RequestBody Map<String,Object> m) { return Result.ok(inventory.save(id,m)); }
    @PutMapping("/vaccines/{id}/enabled") public Result<?> vaccineEnabled(@PathVariable long id,@RequestBody Map<String,Object> m) { inventory.enable(id,m);return Result.ok(); }
    @GetMapping("/receipts") public Result<?> receipts() { return Result.ok(inventory.receipts()); }
    @PostMapping("/receipts") public Result<?> receipt(@RequestBody Map<String,Object> m) { return Result.ok(inventory.receipt(m)); }
    @GetMapping("/inventory-check") public Result<?> inventoryCheck() { return Result.ok(inventory.checkInventory()); }
    @GetMapping("/shifts") public Result<?> shifts(@RequestParam Map<String,Object> m) { return Result.ok(schedule.shifts(m)); }
    @PostMapping("/shifts") public Result<?> draft(@RequestBody Map<String,Object> m) { return Result.ok(schedule.draft(null,m)); }
    @PutMapping("/shifts/{id}") public Result<?> edit(@PathVariable long id,@RequestBody Map<String,Object> m) { return Result.ok(schedule.draft(id,m)); }
    @PutMapping("/shifts/{id}/service-price") public Result<?> price(@PathVariable long id,@RequestBody Map<String,Object> m) { schedule.price(id,m);return Result.ok(); }
    @PutMapping("/appointments/{id}/settlement-reference") public Result<?> settlement(@PathVariable long id,@RequestBody Map<String,Object> m) { schedule.settlement(id,m);return Result.ok(); }
    @DeleteMapping("/shifts/{id}") public Result<?> delete(@PathVariable long id) { schedule.delete(id);return Result.ok(); }
    @PostMapping("/shifts/{id}/publish") public Result<?> publish(@PathVariable long id) { schedule.publish(id);return Result.ok(); }
    @PostMapping("/shifts/{id}/cancel") public Result<?> cancelShift(@PathVariable long id,@RequestBody Map<String,Object> m) { schedule.close(id,true,m);return Result.ok(); }
    @PostMapping("/shifts/{id}/end") public Result<?> end(@PathVariable long id,@RequestBody Map<String,Object> m) { schedule.close(id,false,m);return Result.ok(); }
    @GetMapping("/appointments") public Result<?> appointments(@RequestParam Map<String,Object> m) { return Result.ok(schedule.appointments(m)); }
    @PostMapping("/appointments") public Result<?> book(@RequestBody Map<String,Object> m) { return Result.ok(schedule.book(m)); }
    @PostMapping("/appointments/{id}/cancel") public Result<?> cancel(@PathVariable long id,@RequestBody Map<String,Object> m) { schedule.cancel(id,m);return Result.ok(); }
    @PostMapping("/appointments/{id}/precheck") public Result<?> precheck(@PathVariable long id,@RequestBody Map<String,Object> m) { schedule.precheck(id,m);return Result.ok(); }
    @PostMapping("/appointments/{id}/not-vaccinated") public Result<?> notVaccinated(@PathVariable long id,@RequestBody Map<String,Object> m) { schedule.notVaccinated(id,m);return Result.ok(); }
    @PostMapping("/appointments/{id}/complete") public Result<?> complete(@PathVariable long id,@RequestBody Map<String,Object> m) { return Result.ok(schedule.complete(id,m)); }
    @PostMapping("/appointments/{id}/no-show") public Result<?> noShow(@PathVariable long id,@RequestBody Map<String,Object> m) { schedule.noShow(id,m);return Result.ok(); }
    @GetMapping("/resident/vaccines") public Result<?> catalogue(@RequestParam Map<String,Object> m) { return Result.ok(schedule.catalogue(m)); }
    @GetMapping("/summary") public Result<?> summary() { return Result.ok(schedule.summary()); }
    @GetMapping("/institution") public Result<?> institution() { return Result.ok(settings.institution()); }
}
