/** انتهاء الاشتراك: يبقى الحساب مسجّلاً للتصفح فقط، وتُمنع كل عمليات الكتابة من مكان واحد (قاعدة البيانات). */
export const Frozen = {
  on: false,
  MSG: 'انتهى الاشتراك، التطبيق للتصفح فقط. تواصل معنا للتجديد',
  WRITE_KEYS: new Set(['pay', 'paycustom', 'editsub', 'boardsmgr', 'prices', 'balance']),
}
export class FrozenError extends Error { constructor() { super(Frozen.MSG); this.name = 'FrozenError' } }
