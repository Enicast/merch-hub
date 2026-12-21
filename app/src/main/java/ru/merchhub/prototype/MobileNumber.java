package ru.merchhub.prototype;

/** Editable national part. The +7 prefix is outside the editable buffer. */
final class MobileNumber {
    final String text;
    final int cursor;

    private MobileNumber(String text,int cursor) {
        this.text=text;
        this.cursor=cursor;
    }

    private static String digits(String value) {return value.replaceAll("[^0-9]","");}

    static MobileNumber edit(String old,String raw,int start,int removed,int added,int selection) {
        String number=digits(raw);
        int before=digits(raw.substring(0,start+added)).length();
        if (removed==1 && added==0 && digits(old).equals(number)) {
            // Backspace or forward delete on a separator must still make progress.
            int index=selection>start ? before-1 : before;
            if (index>=0 && index<number.length()) {
                number=number.substring(0,index)+number.substring(index+1);
                before=index;
            }
        }
        if (start==0 && (number.startsWith("7") || number.startsWith("8")) &&
                (number.length()==11 || number.length()==1 || raw.startsWith("+7"))) {
            number=number.substring(1);
            before=Math.max(0,before-1);
        }
        if (number.length()>10 || !raw.matches("[+0-9()\\s.\\p{Zs}\\p{Pd}]*"))
            return new MobileNumber(old,Math.max(0,Math.min(selection,old.length())));
        StringBuilder out=new StringBuilder();
        int caret=0;
        for (int i=0;i<number.length();i++) {
            if (i==0) out.append('(');
            if (i==3) out.append(") ");
            if (i==6 || i==8) out.append('-');
            out.append(number.charAt(i));
            if (i<before) caret=out.length();
        }
        return new MobileNumber(out.toString(),caret);
    }
}
