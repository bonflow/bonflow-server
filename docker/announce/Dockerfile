FROM python:3.13-alpine
RUN pip install --no-cache-dir zeroconf
COPY announce.py /announce.py
CMD ["python", "-u", "/announce.py"]
