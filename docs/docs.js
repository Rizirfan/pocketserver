(function () {
  const root = document.documentElement;
  const themeButtons = document.querySelectorAll('.theme-group button');

  function applyTheme(mode) {
    root.setAttribute('data-theme', mode);
    try { localStorage.setItem('pn_docs_theme', mode); } catch (e) {}
    themeButtons.forEach((b) => b.classList.toggle('active', b.dataset.mode === mode));
  }

  const savedTheme = (function () {
    try { return localStorage.getItem('pn_docs_theme') || 'default'; } catch (e) { return 'default'; }
  })();
  applyTheme(savedTheme);
  themeButtons.forEach((b) => b.addEventListener('click', () => applyTheme(b.dataset.mode)));

  const menuToggle = document.getElementById('menuToggle');
  const leftNav = document.getElementById('leftNav');
  const backdrop = document.getElementById('backdrop');

  function closeNav() {
    if (leftNav) leftNav.classList.remove('open');
    if (backdrop) backdrop.classList.remove('show');
  }
  if (menuToggle) {
    menuToggle.addEventListener('click', () => {
      if (leftNav) leftNav.classList.toggle('open');
      if (backdrop) backdrop.classList.toggle('show');
    });
  }
  if (backdrop) backdrop.addEventListener('click', closeNav);
  if (leftNav) leftNav.querySelectorAll('a').forEach((link) => link.addEventListener('click', closeNav));

  document.querySelectorAll('.copy-btn').forEach((btn) => {
    btn.addEventListener('click', async () => {
      const code = btn.nextElementSibling ? btn.nextElementSibling.innerText : '';
      try {
        await navigator.clipboard.writeText(code);
        btn.textContent = 'Copied!';
      } catch (err) {
        btn.textContent = 'Failed';
      }
      setTimeout(() => { btn.textContent = 'Copy'; }, 1500);
    });
  });

  const searchInput = document.getElementById('docSearch');
  const searchClear = document.getElementById('searchClear');
  const sections = Array.from(document.querySelectorAll('.doc-section'));
  const noResults = document.getElementById('noResults');

  function filterDocs() {
    if (!searchInput) return;
    const q = searchInput.value.trim().toLowerCase();
    if (searchClear) searchClear.style.display = q ? 'grid' : 'none';
    let visible = 0;
    sections.forEach((sec) => {
      const match = !q || sec.innerText.toLowerCase().includes(q);
      sec.classList.toggle('hidden-by-search', !match);
      if (match) visible++;
    });
    if (noResults) noResults.style.display = visible === 0 ? 'block' : 'none';
  }

  if (searchInput) searchInput.addEventListener('input', filterDocs);
  if (searchClear) {
    searchClear.addEventListener('click', () => {
      searchInput.value = '';
      filterDocs();
      searchInput.focus();
    });
  }
})();
