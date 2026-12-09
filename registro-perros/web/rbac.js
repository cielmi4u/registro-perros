// La identidad viene de la sesión HTTP; los permisos vienen de Prolog.
const Rbac = (() => {
  let permisos = [];
  const listo = (async () => {
    try {
      const resp = await fetch('/api/sesion');
      if (resp.status === 401) { location.replace('/login.html'); return; }
      if (!resp.ok) throw new Error();
      const datos = await resp.json();
      permisos = datos.permisos;
      document.getElementById('usuarioActual').textContent = datos.usuario === "visitante" ? "Visitante" : `${datos.usuario} (${datos.rol})`;
      document.querySelectorAll('[data-permiso]').forEach(el => {
        el.disabled = !permisos.includes(el.dataset.permiso);
      });
    } catch (_) {
      document.getElementById('usuarioActual').textContent = 'Sesión no disponible';
    }
  })();
  document.getElementById('cerrarSesion').addEventListener('click', async () => {
    try { const r = await fetch('/api/salir',{method:'POST'}); if(r.ok) location.replace('/login.html'); }
    catch (_) { alert('No se pudo cerrar la sesión. Intenta nuevamente.'); }
  });
  return {listo, puede: p => permisos.includes(p), cabeceras: () => ({}),
    mensajeBloqueo: status => status===401?'Tu sesión no es válida. Vuelve a entrar.':status===403?'No tienes permiso para hacer esto.':null};
})();
