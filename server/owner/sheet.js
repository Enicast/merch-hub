"use strict";
// Small uncompressed OOXML package. Product names are always literal cells.
const Sheet = (() => {
    const enc=new TextEncoder();
    const columns={shelfName:"Название",quantity:"Количество",price:"Цена",name:"В каталоге",amount:"Сумма",cost:"Себестоимость"};
    function table(h,t) {
        const keys=h.mapping?.length?h.mapping:["shelfName","quantity","price"];
        const names=Array.isArray(h.columns)?h.columns:String(h.columns||"").split(",");
        return [keys.map((k,i)=>names[i]||columns[k]),...t.lines.map(r=>keys.map(k=>
            ({shelfName:r.shelfName||r.name,name:r.name,price:r.priceKop/100,cost:r.costKop/100,
                amount:r.priceKop*r.quantity/100,quantity:r.quantity})[k]??""))];
    }
    function csv(rows) {
        return "\ufeff"+rows.map(row=>row.map(x=>typeof x==="number"?String(x).replace(".",","):
            '"'+(/^[\s]*[=@+\-]/.test(x)?"'":"")+String(x).replaceAll('"','""')+'"').join(";")).join("\r\n");
    }
    function zip(files) {
        const local=[],central=[];
        const u=(...nums)=>new Uint8Array(nums.flatMap(n=>[n&255,n>>>8&255]));
        const i=n=>u(n,n>>>16);
        let offset=0,len=0;
        for(const [path,content] of Object.entries(files)) {
            const name=enc.encode(path),data=enc.encode(content);
            let crc=-1;
            for(const b of data){
                crc^=b;
                for(let j=0;j<8;j++)crc=(crc>>>1)^((crc&1)?0xedb88320:0);
            }
            const args=[u(20,0,0,0,33),i(~crc),i(data.length),i(data.length),u(name.length,0)];
            local.push(i(0x04034b50),...args,name,data);
            central.push(i(0x02014b50),u(20),...args,u(0,0,0,0,0),i(offset),name);
            offset+=30+name.length+data.length;len+=46+name.length;
        }
        const n=Object.keys(files).length;
        return new Blob([...local,...central,i(0x06054b50),u(0,0,n,n),i(len),i(offset),u(0)],
            {type:"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"});
    }
    function xlsx(rows) {
        const ns="http://schemas.openxmlformats.org/",rel=ns+"officeDocument/2006/relationships",
            main=ns+"spreadsheetml/2006/main";
        const link=(type,path)=>'<Relationships xmlns="'+ns+'package/2006/relationships"><Relationship Id="rId1" Type="'+
            rel+'/'+type+'" Target="'+path+'"/></Relationships>';
        const xml=x=>String(x).replace(/[\u0000-\u0008\u000b-\u001f]/g,"").replaceAll("&","&amp;").replaceAll("<","&lt;").replaceAll(">","&gt;");
        const cells=rows.map(row=>"<row>"+row.map(x=>typeof x==="number"?"<c><v>"+x+"</v></c>":
            '<c t="inlineStr"><is><t xml:space="preserve">'+xml(x)+'</t></is></c>').join("")+"</row>").join("");
        return zip({"[Content_Types].xml":'<Types xmlns="'+ns+'package/2006/content-types">'+
            '<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>'+
            '<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>'+
            '<Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/></Types>',
            "_rels/.rels":link("officeDocument","xl/workbook.xml"),
            "xl/workbook.xml":'<workbook xmlns="'+main+'" xmlns:r="'+rel+'"><sheets><sheet name="Поставка" sheetId="1" r:id="rId1"/></sheets></workbook>',
            "xl/_rels/workbook.xml.rels":link("worksheet","worksheets/sheet1.xml"),
            "xl/worksheets/sheet1.xml":'<worksheet xmlns="'+main+'"><cols><col min="1" max="6" width="23" customWidth="1"/></cols><sheetData>'+cells+'</sheetData></worksheet>'});
    }
    return {columns,table,csv,xlsx};
})();
if(typeof module!=="undefined")module.exports=Sheet;
