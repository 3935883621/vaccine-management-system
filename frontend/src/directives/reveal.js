// Content is visible by default. Only enhance supported, motion-enabled browsers.
const cleanups = new WeakMap()
export const reveal = {
  mounted(el, binding) {
    if (binding.value === false || !window.IntersectionObserver || !el.animate) return
    const preference = window.matchMedia('(prefers-reduced-motion: reduce)')
    if (preference.matches) return
    let played = false, animation
    const delay = Math.max(0, Math.min(Number(binding.value) || 0, 240))
    const show = (instant = false) => {
      if (played) {
        if (instant) animation?.cancel()
        return
      }
      played = true
      observer.disconnect()
      el.classList.remove('reveal-pending')
      if (!instant && !preference.matches) {
        try {
          animation = el.animate(
            [{ opacity: 0, transform: 'translateY(20px)' }, { opacity: 1, transform: 'translateY(0)' }],
            { duration: 560, delay, easing: 'cubic-bezier(.22,1,.36,1)', fill: 'backwards' },
          )
        } catch { /* Preserve visible content if animation is unavailable. */ }
      }
    }
    const observer = new IntersectionObserver(entries => {
      if (entries.some(entry => entry.isIntersecting)) show()
    }, { threshold: 0.08, rootMargin: '0px 0px -20px 0px' })
    const focus = () => show(true)
    const reduce = event => { if (event.matches) show(true) }
    el.classList.add('reveal-pending')
    el.addEventListener('focusin', focus)
    preference.addEventListener('change', reduce)
    observer.observe(el)
    cleanups.set(el, () => {
      observer.disconnect()
      animation?.cancel()
      el.classList.remove('reveal-pending')
      el.removeEventListener('focusin', focus)
      preference.removeEventListener('change', reduce)
    })
  },
  unmounted(el) {
    cleanups.get(el)?.()
    cleanups.delete(el)
  },
}
