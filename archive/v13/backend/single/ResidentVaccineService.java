package com.vaccine.single;

import com.vaccine.security.Role;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.math.BigDecimal;
import java.util.*;
import static com.vaccine.single.Rules.*;

@Service
@RequiredArgsConstructor
public class ResidentVaccineService {
    private final JdbcTemplate db;
    private final ClinicService clinic;
    public Map<String,Object> list(Map<String,Object> m){
        clinic.role(Role.RESIDENT);int page=m.get("page")==null?1:positive(m,"page"),size=m.get("page_size")==null?12:positive(m,"page_size");check(size<=100&&page<=100000,"分页参数超出范围");
        var shiftFilters=new HashMap<>(m);shiftFilters.remove("status");var shifts=clinic.shifts(shiftFilters);
        String q=optional(m,"q",100),category=optional(m,"service_category",20);if(!category.isBlank())check(Set.of("PROGRAM","NON_PROGRAM").contains(category),"服务类别无效");
        var args=new ArrayList<Object>();var sql=new StringBuilder("SELECT vaccine_id,name,specification FROM vaccine v WHERE enabled=1");
        if(!q.isBlank()){sql.append(" AND (name LIKE ? OR specification LIKE ?)");args.add("%"+q+"%");args.add("%"+q+"%");}
        if(!category.isBlank()){sql.append(" AND EXISTS(SELECT 1 FROM vaccine_batch b WHERE b.vaccine_id=v.vaccine_id AND b.service_category=?)");args.add(category);}
        if(!optional(m,"vaccine_id",30).isBlank()){sql.append(" AND vaccine_id=?");args.add(id(m,"vaccine_id"));}
        sql.append(" ORDER BY vaccine_id");var result=new ArrayList<Map<String,Object>>();
        String only=optional(m,"only_available",5);check(only.isBlank()||Set.of("true","false").contains(only),"仅看可约参数无效");
        for(var vaccine:db.queryForList(sql.toString(),args.toArray())){
            long vaccineId=number(vaccine,"vaccine_id");var matching=shifts.stream().filter(s->number(s,"vaccine_id")==vaccineId).toList();long available=matching.stream().filter(s->number(s,"remaining")>0).count();
            if("true".equals(only)&&available==0)continue;
            var item=new LinkedHashMap<>(vaccine);item.put("available_shift_count",available);item.put("remaining",matching.stream().mapToLong(s->Math.max(0,number(s,"remaining"))).sum());
            var prices=matching.stream().map(s->amount(s,"vaccine_fee").add(amount(s,"service_fee"))).toList();item.put("price_from",prices.stream().min(BigDecimal::compareTo).orElse(null));item.put("price_to",prices.stream().max(BigDecimal::compareTo).orElse(null));
            item.put("service_categories",db.queryForList("SELECT DISTINCT service_category FROM vaccine_batch WHERE vaccine_id=? ORDER BY service_category",String.class,vaccineId));item.put("available_shifts",matching);result.add(item);
        }
        int begin=(page-1)*size,end=Math.min(begin+size,result.size());
        var publicRooms=db.queryForList("SELECT room_id,code,name,location FROM vaccination_room WHERE enabled=1 ORDER BY room_id");
        return Map.of("items",begin>=result.size()?List.of():result.subList(begin,end),"total",result.size(),"page",page,"page_size",size,"rooms",publicRooms);
    }
    public Map<String,Object> detail(long id,Map<String,Object> m){
        var filters=new HashMap<>(m);filters.put("vaccine_id",id);filters.put("page",1);filters.put("page_size",1);filters.put("only_available","false");
        @SuppressWarnings("unchecked") var rows=(List<Map<String,Object>>)list(filters).get("items");check(!rows.isEmpty(),"疫苗不存在或已停用");return rows.getFirst();
    }
}
