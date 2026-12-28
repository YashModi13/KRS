import { Directive, ElementRef, Input, inject } from '@angular/core';

@Directive({
  selector: 'iframe[appSandboxedEmailHtml]',
  standalone: true
})
export class SandboxedEmailHtmlDirective {
  private readonly el = inject<ElementRef<HTMLIFrameElement>>(ElementRef);

  private static readonly FORBIDDEN_TAGS = 'script, iframe, object, embed, form, base, meta[http-equiv]';
  private static readonly URL_ATTRS = ['href', 'src', 'action', 'formaction', 'xlink:href'];

  @Input()
  set appSandboxedEmailHtml(html: string | null | undefined) {
    const iframe = this.el.nativeElement;
    // Enforce strictest iframe sandbox so scripts, forms, popups, and same-origin access are blocked.
    iframe.setAttribute('sandbox', '');
    iframe.srcdoc = html ? this.sanitizePreservingStyles(html) : '';
  }

  private sanitizePreservingStyles(rawHtml: string): string {
    const parser = new DOMParser();
    const doc = parser.parseFromString(rawHtml, 'text/html');

    doc.querySelectorAll(SandboxedEmailHtmlDirective.FORBIDDEN_TAGS).forEach(node => node.remove());

    doc.querySelectorAll('*').forEach(element => {
      const attrs = Array.from(element.attributes);
      for (const attr of attrs) {
        const name = attr.name.toLowerCase();
        const value = attr.value.trim().toLowerCase();
        if (name.startsWith('on')) {
          element.removeAttribute(attr.name);
        } else if (
          SandboxedEmailHtmlDirective.URL_ATTRS.includes(name)
          && this.isUnsafeUrl(value)
        ) {
          element.removeAttribute(attr.name);
        }
      }
    });

    return `<!DOCTYPE html>${doc.documentElement.outerHTML}`;
  }

  private isUnsafeUrl(normalizedValue: string): boolean {
    return normalizedValue.startsWith('javascript:')
      || normalizedValue.startsWith('vbscript:')
      || normalizedValue.startsWith('data:text/html');
  }
}
